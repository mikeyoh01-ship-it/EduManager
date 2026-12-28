# Called only from verify-images.ps1 with its disposable, internal network.
param([string]$NetworkId, [string]$Database, [string]$Client, [Parameter(Mandatory)][string]$GrafanaImage)
$ErrorActionPreference = 'Stop'
$networkInfo = (Invoke-ImageCheck network inspect $NetworkId | ConvertFrom-Json)
if (!$networkInfo.Internal -or $networkInfo.Name -notmatch '^eduops-check-[a-f0-9]{32}$' -or
    !$networkInfo.Containers.PSObject.Properties[$Database] -or
    (Invoke-ImageCheck inspect -f '{{.HostConfig.NetworkMode}}' $Client) -ne "container:$Database") {
    throw 'Run via verify-images.ps1 -Monitoring on an isolated fixture.'
}
$promImage = 'prom/prometheus:v3.17.0'
$amImage = 'prom/alertmanager@sha256:4e3d029e69c7f61dd53a2b31a3dc427a2b81736cffca185c0854075e07969e36'
$base = @('--rm','--pull=never','-d','--network',$NetworkId)
$rules = "${PSScriptRoot}/../eduops.rules.yml:/etc/prometheus/eduops.rules.yml:ro"
$source = Get-Content "$PSScriptRoot/../prometheus.yml" -Raw
$tmp = New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N')))
$utf8 = [Text.UTF8Encoding]::new($false)
$prom = $am = $receiver = $exporter = $grafana = $null
function Start-TestExporter {
    Invoke-ImageCheck run @base --network-alias postgres-exporter -e DATA_SOURCE_URI=app:5432/eduops?sslmode=disable -e DATA_SOURCE_USER=edu_monitor -e DATA_SOURCE_PASS_FILE=/run/secrets/monitor_password -v "$($tmp.FullName)/password:/run/secrets/monitor_password:ro" prometheuscommunity/postgres-exporter:v0.21.1
}
function Test-GrafanaQueries {
    $expressions = [ordered]@{
        A = 'up{job="eduops"}'
        B = 'up{job="postgres"}'
        C = 'pg_up{job="postgres"}'
    }
    $queries = foreach ($ref in $expressions.Keys) {
        @{
            refId = $ref
            datasource = @{ type = 'prometheus'; uid = 'eduops-test' }
            expr = $expressions[$ref]
            instant = $true
            range = $false
            format = 'time_series'
            intervalMs = 1000
            maxDataPoints = 300
        }
    }
    $now = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $body = @{ queries = $queries; from = [string]($now - 300000); to = [string]$now } |
        ConvertTo-Json -Depth 6 -Compress
    $reply = $body | docker exec -i $Client curl -fsS --max-time 20 -u fixture:fixture-grafana -H 'Content-Type: application/json' --data-binary '@-' http://grafana:3000/api/ds/query
    if ($LASTEXITCODE -ne 0) { throw 'Grafana datasource query request failed.' }
    $results = (($reply -join "`n") | ConvertFrom-Json).results
    foreach ($ref in $expressions.Keys) {
        $result = $results.$ref
        if (!$result -or $result.error -or @($result.frames).Count -ne 1) {
            throw "Expected one Grafana result frame for $ref."
        }
        $frame = $result.frames[0]
        if ($frame.schema.refId -ne $ref -or $frame.schema.fields[1].type -ne 'number' -or
            $frame.data.values[1].Count -ne 1 -or $frame.data.values[1][0] -ne 1) {
            throw "Expected one healthy Grafana sample for $ref."
        }
    }
    Write-Output 'Grafana plugin returned healthy app, exporter and database samples.'
}
function Wait-TestMetrics {
    $url = 'http://grafana:3000/api/datasources/proxy/uid/eduops-test/api/v1/query?query='
    # A PromQL union drops series sharing job/instance even if the metric names differ.
    $query = [uri]::EscapeDataString('{__name__=~"up|pg_up",job=~"eduops|postgres"}')
    for ($i=0; $i -lt 60; $i++) {
        $response = docker exec $Client curl -fs --max-time 4 -u fixture:fixture-grafana "$url$query"
        if ($LASTEXITCODE -eq 0) {
            $samples = ($response | ConvertFrom-Json).data.result
            $healthy = @($samples | Where-Object { $_.value[1] -eq '1' } |
                ForEach-Object { "$($_.metric.job)/$($_.metric.__name__)" } | Sort-Object)
            if (($healthy -join ',') -eq 'eduops/up,postgres/pg_up,postgres/up') { return }
        }
        Start-Sleep -Seconds 2
    }
    throw "Grafana metrics check failed: $healthy"
}
function Wait-TestNotification([string]$State, [string]$Name, [string]$Job, [string]$Instance) {
    for ($i=0; $i -lt 55; $i++) {
        foreach ($line in (Invoke-ImageCheck logs $receiver)) {
            if (!$line.StartsWith('{')) { continue }
            $event = $line | ConvertFrom-Json
            foreach ($alert in $event.alerts) {
                if ($alert.labels.alertname -eq $Name -and $alert.labels.job -eq $Job -and
                    $alert.labels.instance -eq $Instance -and $alert.status -eq $State -and
                    $alert.labels.severity -eq 'critical' -and $event.receiver -eq 'operations' -and
                    $event.status -eq $State -and $alert.startsAt -and $alert.fingerprint) {
                    return "$($alert.fingerprint)/$($alert.startsAt)"
                }
            }
        }
        Start-Sleep -Seconds 2
    }
    throw "No $State notification for $Name on $Instance."
}
try {
    $config = $source.Replace('interval: 30s','interval: 3s')
    [IO.File]::WriteAllText("$($tmp.FullName)/webhook",'http://receiver:8099/test',$utf8)
    [IO.File]::WriteAllText("$($tmp.FullName)/prometheus.yml",$config,$utf8)
    [IO.File]::WriteAllText("$($tmp.FullName)/password",'fixture-monitor',$utf8)
    Invoke-ImageCheck run --rm --pull=never --network none -v $rules -v "${PSScriptRoot}/../prometheus.yml:/check.yml:ro" --entrypoint /bin/promtool $promImage check config /check.yml
    Invoke-ImageCheck run --rm --pull=never --network none -v $rules -v "${PSScriptRoot}/rules.test.yml:/test.yml:ro" --entrypoint /bin/promtool $promImage test rules /test.yml
    Invoke-ImageCheck exec $Database psql -U postgres -d eduops -v ON_ERROR_STOP=1 -c "CREATE ROLE edu_monitor LOGIN PASSWORD 'fixture-monitor'; GRANT pg_monitor TO edu_monitor;"
    $receiver = Invoke-ImageCheck run @base --network-alias receiver -v "${PSScriptRoot}/Receiver.java:/Receiver.java:ro" --entrypoint java maven:3.9-eclipse-temurin-21 /Receiver.java
    $am = Invoke-ImageCheck run @base --network-alias alertmanager --cap-drop ALL --security-opt no-new-privileges:true -v "${PSScriptRoot}/alertmanager.yml:/etc/alertmanager/alertmanager.yml:ro" -v "$($tmp.FullName)/webhook:/run/secrets/alert_webhook:ro" $amImage --config.file=/etc/alertmanager/alertmanager.yml --storage.path=/alertmanager --cluster.listen-address=
    $exporter = Start-TestExporter
    $prom = Invoke-ImageCheck run @base --network-alias prometheus -v $rules -v "${PSScriptRoot}/targets.json:/etc/prometheus/alertmanagers/targets.json:ro" -v "$($tmp.FullName)/prometheus.yml:/etc/prometheus/prometheus.yml:ro" $promImage
    $grafana = Invoke-ImageCheck run @base --network-alias grafana -e GF_SECURITY_ADMIN_USER=fixture -e GF_SECURITY_ADMIN_PASSWORD=fixture-grafana -e GF_PLUGINS_PREINSTALL_DISABLED=true -e GF_ANALYTICS_REPORTING_ENABLED=false -e GF_ANALYTICS_CHECK_FOR_UPDATES=false -v "${PSScriptRoot}/datasource.yml:/etc/grafana/provisioning/datasources/test.yml:ro" $GrafanaImage
    Wait-TestMetrics
    Write-Output 'Grafana read both up metrics and pg_up from Prometheus.'
    # A successful proxy request alone does not exercise the datasource backend.
    $health = Invoke-ImageCheck exec $Client curl -fsS --max-time 15 -u fixture:fixture-grafana http://grafana:3000/api/datasources/uid/eduops-test/health
    if ((($health -join "`n") | ConvertFrom-Json).status -ne 'OK') {
        throw 'Grafana Prometheus datasource backend health check failed.'
    }
    Write-Output 'Grafana Prometheus datasource backend health verified.'
    Test-GrafanaQueries
    Invoke-ImageCheck stop -t 3 $exporter | Out-Null
    $exporter = $null
    $started = Wait-TestNotification firing EduOpsTargetDown postgres postgres-exporter:9187
    Write-Output 'Webhook received firing notification.'
    $exporter = Start-TestExporter
    Wait-TestMetrics
    if (!$started -or (Wait-TestNotification resolved EduOpsTargetDown postgres postgres-exporter:9187) -ne $started) { throw 'Alert start mismatch.' }
    Write-Output 'Webhook received matching resolved notification.'
    $sql = @('exec',$Database,'psql','-U','postgres','-d','eduops','-v','ON_ERROR_STOP=1','-c')
    Invoke-ImageCheck @sql "ALTER ROLE edu_monitor NOLOGIN; SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename='edu_monitor';" | Out-Null
    Invoke-ImageCheck pause $Client | Out-Null
    try {
        $dbAlert = Wait-TestNotification firing EduOpsPostgresUnavailable postgres postgres-exporter:9187
        $appAlert = Wait-TestNotification firing EduOpsTargetDown eduops app:8081
        Write-Output 'Database connectivity and application alerts received.'
    } finally {
        Invoke-ImageCheck unpause $Client | Out-Null
        Invoke-ImageCheck @sql 'ALTER ROLE edu_monitor LOGIN;' | Out-Null
    }
    Wait-TestMetrics
    if ((Wait-TestNotification resolved EduOpsPostgresUnavailable postgres postgres-exporter:9187) -ne $dbAlert -or
        (Wait-TestNotification resolved EduOpsTargetDown eduops app:8081) -ne $appAlert) {
        throw 'Recovery notifications do not match the original incidents.'
    }
    Write-Output 'Three matching critical firing/resolved pairs verified.'
    Test-GrafanaQueries
} finally {
    foreach ($id in @($grafana,$prom,$exporter,$am,$receiver)) {
        if ($id) { docker stop -t 3 $id | Out-Null }
    }
    foreach ($file in 'password','prometheus.yml','webhook') {
        $path = Join-Path $tmp.FullName $file
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    Remove-Item -LiteralPath $tmp.FullName
}
