# Only disposable containers share the synthetic dump. No host DB or data volumes.
param([string]$TargetImage = 'eduops-db:alpine-review-1216', [switch]$RoundTrip,
      [string]$SourceImage = 'eduops-db:review-v51-1216',
      [string]$StorageImage = 'eduops-restic:review-v51-1215',
      [ValidateSet(51,53)][int]$SchemaVersion = 51)
$ErrorActionPreference = 'Stop'
$migrations = (Resolve-Path "$PSScriptRoot/../../backend/src/main/resources/db/migration").Path
$checks = (Resolve-Path "$PSScriptRoot/../migration").Path
$store = docker run --rm --pull=never -d --network none -v /transfer --entrypoint sleep $StorageImage 1200
if ($LASTEXITCODE) { throw 'Cannot start temporary dump storage.' }
try {
    $phases = @('source','target')
    if ($RoundTrip) { $phases += 'rollback' }
    foreach ($phase in $phases) {
        $image = if ($phase -eq 'target') { $TargetImage } else { $SourceImage }
        $db = docker run --rm --pull=never -d --network none --volumes-from $store -e POSTGRES_DB=eduops_book_import_test -e POSTGRES_PASSWORD=postgres -e 'POSTGRES_INITDB_ARGS=--auth-local=peer --auth-host=scram-sha-256' -e POSTGRES_HOST_AUTH_METHOD=scram-sha-256 -v "${migrations}:/migrations:ro" -v "${checks}:/checks:ro" -v "${PSScriptRoot}/check-alpine-import.sh:/verify.sh:ro" $image
        if ($LASTEXITCODE) { throw "Cannot start $phase database." }
        try {
            docker exec $db chown postgres:postgres /transfer
            if ($LASTEXITCODE) { throw 'Cannot prepare transfer directory.' }
            docker exec -u postgres $db bash /verify.sh $phase $RoundTrip.IsPresent $SchemaVersion
            if ($LASTEXITCODE -eq 43 -and $phase -eq 'target') {
                throw 'Candidate blocked: mixed-name ordering differs after logical restore.'
            }
            if ($LASTEXITCODE) { throw "Logical transfer failed at $phase." }
        } finally { docker stop -t 3 $db | Out-Null }
    }
} finally { docker stop -t 1 $store | Out-Null }
