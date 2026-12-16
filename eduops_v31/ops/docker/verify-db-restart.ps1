# Disposable PostgreSQL process failure. No Compose services or host data mounts.
[CmdletBinding()]
param([string]$DbImage = 'eduops-db:review-v51-1215')
$ErrorActionPreference = 'Stop'
$id = $null
$fixture = $null
$network = $null
function Test-DrillLogin {
    # Check actual rules as well as the app network, loopback and local socket.
    $rules = Invoke-RestartDocker exec -u postgres $id psql -XAtqw -U postgres -d eduops -c "SELECT count(*) FROM pg_hba_file_rules WHERE error IS NOT NULL OR auth_method IS DISTINCT FROM CASE WHEN type='local' THEN 'peer' ELSE 'scram-sha-256' END;"
    if ($rules -ne '0') { throw 'Unexpected PostgreSQL authentication rule.' }
    Invoke-RestartDocker exec -u root $id bash -ec "if psql -XAtqw -U postgres -d eduops -c 'SELECT 1' >/tmp/socket-test 2>&1; then exit 1; fi; grep -q 'Peer authentication failed' /tmp/socket-test"
    Invoke-RestartDocker exec -e PGPASSWORD=invalid-fixture $id bash -ec "if psql -XAtqw -h 127.0.0.1 -U postgres -d eduops -c 'SELECT 1' >/tmp/tcp-test 2>&1; then exit 1; fi; grep -q 'password authentication failed' /tmp/tcp-test"
    $client = @('run','--rm','--pull=never','--network',$network)
    $value = Invoke-RestartDocker @client --entrypoint psql -e PGPASSWORD=fixture-only $DbImage -XAtqw -h db -U postgres -d eduops -c "SELECT current_database(),current_setting('TimeZone'),current_setting('server_version_num')::int / 10000;"
    if ($value -ne 'eduops|Asia/Seoul|17') { throw "Unexpected database settings: $value" }
    Invoke-RestartDocker @client --entrypoint bash -e PGPASSWORD=invalid-fixture $DbImage -c "set -eu; if psql -XAtqw -h db -U postgres -d eduops -c 'SELECT 1' >/tmp/login 2>&1; then exit 1; fi; grep -q 'password authentication failed' /tmp/login"
}
function Invoke-RestartDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed." }
}
function Wait-DrillDatabase([int]$ExpectedRestarts) {
    $wait = [Diagnostics.Stopwatch]::StartNew()
    do {
        $count = [int](Invoke-RestartDocker inspect -f '{{.RestartCount}}' $id)
        if ($count -gt $ExpectedRestarts) { throw 'Unexpected repeated DB restart.' }
        if ($count -eq $ExpectedRestarts) {
            docker exec $id pg_isready -q -h 127.0.0.1 -U postgres 2>$null
            if (!$LASTEXITCODE) { return }
        }
        Start-Sleep -Milliseconds 500
    } while ($wait.Elapsed.TotalSeconds -lt 120)
    throw 'Timed out waiting for the disposable database.'
}
try {
    $compose = (Invoke-RestartDocker compose --env-file "$PSScriptRoot/.env.example" -f "$PSScriptRoot/compose.yaml" config --format json) -join "`n" | ConvertFrom-Json
    if ($compose.services.db.restart -ne 'unless-stopped') { throw 'Unexpected database restart policy.' }
    $envDb = $compose.services.db.environment
    if ($envDb.POSTGRES_PASSWORD_FILE -ne '/run/secrets/db_admin' -or $envDb.POSTGRES_DB -ne 'eduops' -or
        $envDb.POSTGRES_USER -ne 'postgres' -or $envDb.TZ -ne 'Asia/Seoul') { throw 'Unexpected Compose DB settings.' }
    $fixture = New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N')))
    [IO.File]::WriteAllText((Join-Path $fixture.FullName 'db_admin'), 'fixture-only')
    $network = Invoke-RestartDocker network create --internal "eduops-drill-$($fixture.Name)"
    $id = Invoke-RestartDocker create --pull=never --network $network --network-alias db --restart unless-stopped -e POSTGRES_PASSWORD_FILE=/run/secrets/db_admin -e "POSTGRES_INITDB_ARGS=$($envDb.POSTGRES_INITDB_ARGS)" -e "POSTGRES_HOST_AUTH_METHOD=$($envDb.POSTGRES_HOST_AUTH_METHOD)" -e POSTGRES_DB=eduops -e POSTGRES_USER=postgres -e TZ=Asia/Seoul $DbImage
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Invalid drill container ID.' }
    Invoke-RestartDocker cp $fixture.FullName "${id}:/run/secrets"
    Invoke-RestartDocker start $id | Out-Null
    Wait-DrillDatabase 0
    Test-DrillLogin
    $sql = @('exec','-u','postgres',$id,'psql','-U','postgres','-d','eduops','-XAtq','-v','ON_ERROR_STOP=1','-c')
    Invoke-RestartDocker @sql 'CREATE TABLE drill_marker (amount integer); INSERT INTO drill_marker VALUES (900);'
    # Allow Docker's restart policy to become active before interrupting PostgreSQL.
    Start-Sleep -Seconds 11
    # Hold a second write open. Its transaction must not survive the interruption.
    Invoke-RestartDocker exec -u postgres -d -e PGAPPNAME=drill_pending $id psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -c 'BEGIN; INSERT INTO drill_marker VALUES (77); SELECT pg_sleep(180); ROLLBACK;'
    $wait = [Diagnostics.Stopwatch]::StartNew()
    do {
        $pending = Invoke-RestartDocker @sql "SELECT count(*) FROM pg_stat_activity WHERE application_name='drill_pending' AND wait_event='PgSleep' AND backend_xid IS NOT NULL;"
        if ($pending -eq '1') { break }
        if ($wait.Elapsed.TotalSeconds -gt 30) { throw 'Uncommitted drill transaction not observed.' }
        Start-Sleep -Milliseconds 250
    } while ($true)
    $timer = [Diagnostics.Stopwatch]::StartNew()
    Invoke-RestartDocker exec --user postgres $id pg_ctl -D /var/lib/postgresql/data -m immediate -W stop
    Wait-DrillDatabase 1
    $row = Invoke-RestartDocker @sql 'SELECT count(*),sum(amount),pg_is_in_recovery() FROM drill_marker;'
    if ($row -ne '1|900|f') { throw 'Committed marker missing or database still recovering.' }
    Invoke-RestartDocker @sql 'INSERT INTO drill_marker VALUES (125);'
    $after = Invoke-RestartDocker @sql 'SELECT count(*),sum(amount) FROM drill_marker;'
    if ($after -ne '2|1025') { throw 'Post-restart write check failed.' }
    $timer.Stop()
    Test-DrillLogin
    Write-Output "DB_RESTART_MS $($timer.ElapsedMilliseconds)"
} finally {
    try {
        if ($id -match '^[a-f0-9]{64}$') {
            Invoke-RestartDocker rm -f -v $id | Out-Null
        }
    } finally {
        if ($fixture) {
            Remove-Item -LiteralPath (Join-Path $fixture.FullName 'db_admin') -ErrorAction SilentlyContinue
            Remove-Item -LiteralPath $fixture.FullName
        }
        if ($network -match '^[a-f0-9]{64}$') { Invoke-RestartDocker network rm $network | Out-Null }
    }
}
