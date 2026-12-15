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
function Wait-TestNotification([string]$State) {
    for ($i=0; $i -lt 55; $i++) {
        foreach ($line in (Invoke-ImageCheck logs $receiver)) {
            if (!$line.StartsWith('{')) { continue }
            $event = $line | ConvertFrom-Json
            foreach ($alert in $event.alerts) {
                if ($alert.labels.alertname -eq 'EduOpsTargetDown' -and $alert.labels.job -eq 'postgres' -and
                    $alert.labels.instance -eq 'postgres-exporter:9187' -and $alert.status -eq $State -and
                    $event.status -eq $State) { return $alert.startsAt }
            }
        }
        Start-Sleep -Seconds 2
    }
    throw "No $State notification for the test exporter."
}
try {
    $config = $source.Replace('interval: 30s','interval: 3s') + @'

alerting:
  alertmanagers:
    - static_configs:
        - targets: ['alertmanager:9093']
'@
    [IO.File]::WriteAllText("$($tmp.FullName)/prometheus.yml",$config,$utf8)
    [IO.File]::WriteAllText("$($tmp.FullName)/password",'fixture-monitor',$utf8)
    Invoke-ImageCheck run --rm --pull=never --network none -v $rules -v "${PSScriptRoot}/../prometheus.yml:/check.yml:ro" --entrypoint /bin/promtool $promImage check config /check.yml
    Invoke-ImageCheck run --rm --pull=never --network none -v $rules -v "${PSScriptRoot}/rules.test.yml:/test.yml:ro" --entrypoint /bin/promtool $promImage test rules /test.yml
    Invoke-ImageCheck exec $Database psql -U postgres -d eduops -v ON_ERROR_STOP=1 -c "CREATE ROLE edu_monitor LOGIN PASSWORD 'fixture-monitor'; GRANT pg_monitor TO edu_monitor;"
    $receiver = Invoke-ImageCheck run @base --network-alias receiver -v "${PSScriptRoot}/Receiver.java:/Receiver.java:ro" --entrypoint java maven:3.9-eclipse-temurin-21 /Receiver.java
    $am = Invoke-ImageCheck run @base --network-alias alertmanager -v "${PSScriptRoot}/alertmanager.yml:/etc/alertmanager/alertmanager.yml:ro" $amImage --config.file=/etc/alertmanager/alertmanager.yml --cluster.listen-address=
    $exporter = Start-TestExporter
    $prom = Invoke-ImageCheck run @base --network-alias prometheus -v $rules -v "$($tmp.FullName)/prometheus.yml:/etc/prometheus/prometheus.yml:ro" $promImage
    $grafana = Invoke-ImageCheck run @base --network-alias grafana -e GF_SECURITY_ADMIN_USER=fixture -e GF_SECURITY_ADMIN_PASSWORD=fixture-grafana -e GF_PLUGINS_PREINSTALL_DISABLED=true -e GF_ANALYTICS_REPORTING_ENABLED=false -e GF_ANALYTICS_CHECK_FOR_UPDATES=false -v "${PSScriptRoot}/datasource.yml:/etc/grafana/provisioning/datasources/test.yml:ro" $GrafanaImage
    Wait-TestMetrics
    Write-Output 'Grafana read both up metrics and pg_up from Prometheus.'
    Invoke-ImageCheck stop -t 3 $exporter | Out-Null
    $exporter = $null
    $started = Wait-TestNotification firing
    Write-Output 'Webhook received firing notification.'
    $exporter = Start-TestExporter
    Wait-TestMetrics
    if (!$started -or (Wait-TestNotification resolved) -ne $started) { throw 'Alert start mismatch.' }
    Write-Output 'Webhook received matching resolved notification.'
} finally {
    foreach ($id in @($grafana,$prom,$exporter,$am,$receiver)) {
        if ($id) { docker stop -t 3 $id | Out-Null }
    }
    foreach ($file in 'password','prometheus.yml') {
        $path = Join-Path $tmp.FullName $file
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    Remove-Item -LiteralPath $tmp.FullName
}
