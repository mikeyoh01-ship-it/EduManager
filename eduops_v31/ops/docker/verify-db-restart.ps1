# Disposable PostgreSQL process failure. No Compose services or host data mounts.
[CmdletBinding()]
param([string]$DbImage = 'eduops-db:review-v51-1215')
$ErrorActionPreference = 'Stop'
$id = $null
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
    $id = Invoke-RestartDocker run --pull=never -d --network none --restart unless-stopped -e POSTGRES_PASSWORD=fixture-only $DbImage
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Invalid drill container ID.' }
    Wait-DrillDatabase 0
    $sql = @('exec',$id,'psql','-U','postgres','-XAtq','-v','ON_ERROR_STOP=1','-c')
    Invoke-RestartDocker @sql 'CREATE TABLE drill_marker (amount integer); INSERT INTO drill_marker VALUES (900);'
    # Allow Docker's restart policy to become active before interrupting PostgreSQL.
    Start-Sleep -Seconds 11
    $timer = [Diagnostics.Stopwatch]::StartNew()
    Invoke-RestartDocker exec --user postgres $id pg_ctl -D /var/lib/postgresql/data -m immediate -W stop
    Wait-DrillDatabase 1
    $row = Invoke-RestartDocker @sql 'SELECT count(*),sum(amount),pg_is_in_recovery() FROM drill_marker;'
    if ($row -ne '1|900|f') { throw 'Committed marker missing or database still recovering.' }
    $timer.Stop()
    Write-Output "DB_RESTART_MS $($timer.ElapsedMilliseconds)"
} finally {
    if ($id -match '^[a-f0-9]{64}$') {
        Invoke-RestartDocker rm -f -v $id | Out-Null
    }
}
