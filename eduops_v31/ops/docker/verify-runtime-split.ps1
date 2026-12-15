# Compare local images from the same source build, without starting Compose services.
[CmdletBinding()]
param([Parameter(Mandatory)][string]$RuntimeImage,
      [Parameter(Mandatory)][string]$ReviewImage)
$ErrorActionPreference = 'Stop'
function Invoke-SplitDocker {
    & docker @args
    if ($LASTEXITCODE) { throw "Docker $($args[0]) failed." }
}
$previousRoot = $env:MIGRATION_REVIEW_DIR
Push-Location $PSScriptRoot
try {
    $env:MIGRATION_REVIEW_DIR = '/srv/eduops-test-fixtures'
    $base = @('compose','--env-file','.env.example','-f','compose.yaml')
    $normal = (Invoke-SplitDocker @base config --format json | ConvertFrom-Json).services.app
    $review = (Invoke-SplitDocker @base -f compose.migration-review.yaml config --format json | ConvertFrom-Json).services.app
    if ($normal.image -eq $review.image -or $normal.build.args.MIGRATION_REVIEW -eq 'true' -or
        $normal.environment.EDUOPS_MIGRATION_ROOT -or $review.build.args.MIGRATION_REVIEW -ne 'true' -or
        $review.environment.EDUOPS_MIGRATION_ROOT -ne '/srv/eduops-review') {
        throw 'Unexpected Compose migration settings.'
    }
    $options = @('run','--rm','--pull=never','--network','none','--read-only','--entrypoint','sh')
    $runtimeCheck = @'
set -eu
test $(id -u) -eq 10001
test ! -e /opt/eduops/migration
test ! -e /mnt/migration/admin_review.py
if command -v python3 || dpkg-query -W | grep -Eq '^(lib)?python3'; then exit 1; fi
sha256sum /app/app.jar
'@
    $reviewCheck = @'
set -eu
test $(id -u) -eq 10001
python3 -IB -c 'import sys; assert sys.version_info >= (3,11)'
cd /opt/eduops/migration
for script in admin_review.py review_batch.py source_rows.py check_source_inventory.py; do
    test -s $script
    test ! -w $script
done
sha256sum /app/app.jar
'@
    $first = Invoke-SplitDocker @options $RuntimeImage -ec $runtimeCheck.Replace("`r",'')
    $second = Invoke-SplitDocker @options $ReviewImage -ec $reviewCheck.Replace("`r",'')
    if (!$first -or $first -ne $second) { throw 'Application JAR mismatch.' }
    Write-Output "Compose and runtime split passed. $first"
} finally {
    $env:MIGRATION_REVIEW_DIR = $previousRoot
    Pop-Location
}
