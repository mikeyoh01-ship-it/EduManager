# Synthetic recovery only. No host data, ports, Compose deployment or existing backup repository.
[CmdletBinding()]
param(
    [string]$DbImage = 'eduops-db:restore-check',
    [string]$BaoImage = 'eduops-bao:review-v51-p1',
    [string]$ResticImage = 'restic/restic:0.18.0',
    [string]$MavenCache = 'eduops-m2',
    [ValidateNotNullOrEmpty()][string]$RestoreBaoImage = $BaoImage
)
$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path (Join-Path $PSScriptRoot '../../backend')).Path
$checks = (Resolve-Path (Join-Path $PSScriptRoot 'recovery')).Path
. "$checks/measure-objectives.ps1"
$store = $db = $bao = $app = $null
$times = [ordered]@{}
$timer = [Diagnostics.Stopwatch]::new()
function Complete-RecoveryPhase([string]$Name) {
    $times[$Name] = $timer.ElapsedMilliseconds
    Write-Output "Phase $Name $($times[$Name]) ms"
    $timer.Restart()
}
function Invoke-RecoveryDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}
function Start-RecoveryDatabase {
    Invoke-RecoveryDocker run @common -v "${PSScriptRoot}/pgbackrest.conf.example:/template.conf:ro" --entrypoint sleep $DbImage 1800
}
function Start-RecoveryTransit([string]$Image) {
    Invoke-RecoveryDocker run @common -v "${PSScriptRoot}/openbao.hcl:/template.hcl:ro" --entrypoint sh $Image /check/bao.sh serve
}
Push-Location $PSScriptRoot
try {
    $base = @('compose','--env-file','.env.example','-f','compose.yaml')
    Invoke-RecoveryDocker @base config --quiet
    $overlay = $base + @('-f','compose.backup.yaml')
    $plan = (Invoke-RecoveryDocker @overlay config --format json) -join "`n" | ConvertFrom-Json
    $mounts = @($plan.services.db.volumes | Where-Object { $_.target -in @('/backup/pgbackrest','/etc/pgbackrest/pgbackrest.conf') })
    if ($mounts.Count -ne 2 -or ($mounts | Where-Object { $_.bind.create_host_path })) {
        throw 'Missing backup bind mounts or unexpected directory creation.'
    }
    if ($plan.services.db.command -notcontains 'archive_mode=on' -or
        $plan.services.db.volumes.target -notcontains '/backup/pgbackrest' -or
        $plan.services.app.volumes.target -notcontains '/var/lib/eduops/files' -or
        !$plan.networks.data.internal) { throw 'Unexpected backup deployment layout.' }
    Invoke-RecoveryDocker @overlay -f compose.migrate.yaml config --quiet
    Invoke-RecoveryDocker run --rm --pull=never --network none --tmpfs /mounted -v "${PSScriptRoot}/check-repository.awk:/check-repository.awk:ro" -v "${PSScriptRoot}/backup.sh:/backup.sh:ro" -v "${checks}:/check:ro" --entrypoint bash $DbImage /check/guard.sh
    Invoke-RecoveryDocker volume inspect --format '{{.Name}}' $MavenCache | Out-Null
    $store = Invoke-RecoveryDocker run --rm --pull=never -d --network none -v /drill --entrypoint sleep $ResticImage 1800
    $common = @('--rm','--pull=never','-d','--network',"container:$store",'--volumes-from',$store,'--user','0','-v',"${checks}:/check:ro")
    $db = Start-RecoveryDatabase
    Invoke-RecoveryDocker exec $db bash /check/db.sh prepare
    $bao = Start-RecoveryTransit $BaoImage
    Invoke-RecoveryDocker exec $bao bao version
    Invoke-RecoveryDocker exec $bao sh /check/bao.sh prepare
    $app = Invoke-RecoveryDocker run @common -v "${backend}:/source:ro" -v "${MavenCache}:/cache:ro" -w /work --entrypoint sleep maven:3.9-eclipse-temurin-21 1800
    Invoke-RecoveryDocker exec $app bash /check/app.sh upload
    $files = @('run','--rm','--pull=never','--network','none','--volumes-from',$store,'-v',"${checks}:/check:ro",'--entrypoint','sh',$ResticImage,'/check/files.sh')
    $timer.Start()
    Invoke-RecoveryDocker exec $db bash /check/db.sh backup
    Complete-RecoveryPhase 'dbFullBackup'
    # Start each interval before capture so the reported age is a conservative bound.
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $keysAt = $clock.Elapsed
    Invoke-RecoveryDocker exec $bao sh /check/bao.sh snapshot
    Complete-RecoveryPhase 'raftSnapshot'
    $filesAt = $clock.Elapsed
    Invoke-RecoveryDocker @files backup
    Complete-RecoveryPhase 'resticBackupAndCheck'
    $dbAt = $clock.Elapsed
    Invoke-RecoveryDocker exec $db bash /check/db.sh point
    Complete-RecoveryPhase 'pointAndWalCheck'
    $stopAt = $clock.Elapsed
    Invoke-RecoveryDocker stop -t 3 $db $bao | Out-Null
    $db = $bao = $null
    Complete-RecoveryPhase 'stopOriginals'
    Invoke-RecoveryDocker @files restore
    Complete-RecoveryPhase 'resticRestoreAndVerify'
    $db = Start-RecoveryDatabase
    Invoke-RecoveryDocker exec $db bash /check/db.sh restore
    Complete-RecoveryPhase 'dbRestoreAndVerify'
    $bao = Start-RecoveryTransit $RestoreBaoImage
    Invoke-RecoveryDocker exec $bao bao version
    Invoke-RecoveryDocker exec $bao sh /check/bao.sh restore
    Complete-RecoveryPhase 'raftRestoreAndUnseal'
    Invoke-RecoveryDocker exec $app bash /check/app.sh download
    $verifiedAt = $clock.Elapsed
    Complete-RecoveryPhase 'appDownloadTest'
    $first = Measure-RecoveryObjectives $dbAt $filesAt $keysAt $stopAt $verifiedAt
    $times['stopToVerifiedDownload'] = $first.elapsedMs.download
    $dbAt = $clock.Elapsed
    Invoke-RecoveryDocker exec $db bash /check/db.sh resume
    Complete-RecoveryPhase 'resumeArchiveAndBackup'
    $stopAt = $clock.Elapsed
    Invoke-RecoveryDocker stop -t 3 $db | Out-Null
    $db = $null
    $db = Start-RecoveryDatabase
    Invoke-RecoveryDocker exec $db bash /check/db.sh restore-again
    Complete-RecoveryPhase 'secondDbRestoreAndVerify'
    Invoke-RecoveryDocker exec $app bash /check/app.sh download
    $verifiedAt = $clock.Elapsed
    Complete-RecoveryPhase 'secondAppDownloadTest'
    $second = Measure-RecoveryObjectives $dbAt $filesAt $keysAt $stopAt $verifiedAt
    Write-Output ('RECOVERY_MS ' + ($times | ConvertTo-Json -Compress))
    $results = [ordered]@{ coordinated = $first; databaseRestart = $second }
    Write-Output ('RECOVERY_OBJECTIVES ' + ($results | ConvertTo-Json -Depth 5 -Compress))
    if (!$first.withinTargets -or !$second.withinTargets) { throw 'Synthetic recovery exceeded an initial target.' }
    Write-Output 'Coordinated database, Raft and attachment recovery passed.'
} finally {
    foreach ($id in @($app,$bao,$db,$store)) {
        if ($id) { docker stop -t 3 $id | Out-Null }
    }
    Pop-Location
}
