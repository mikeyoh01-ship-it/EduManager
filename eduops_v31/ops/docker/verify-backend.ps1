# Offline integration tests only. Never mount the synthetic signature in production.
[CmdletBinding()]
param(
    [string]$ClamImage = 'clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd',
    [string]$MavenCache = 'eduops-m2',
    [string]$DbImage = 'postgres:17-bookworm'
)
$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path (Join-Path $PSScriptRoot '../../backend')).Path
$maven = 'maven:3.9-eclipse-temurin-21'
$database = $null
$scanner = $null

function Invoke-VerificationDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}

Invoke-VerificationDocker volume inspect --format '{{.Name}}' $MavenCache | Out-Null
$fixture = 'EDUOPS_CLAMAV_FIXTURE_SIGNATURE_V1'
$hex = [BitConverter]::ToString([Text.Encoding]::ASCII.GetBytes($fixture)).Replace('-', '').ToLowerInvariant()
$startScanner = @'
mkdir /tmp/fixture
echo 'EduOps.Test:0:*:'$MARKER_HEX > /tmp/fixture/eduops.ndb
printf '%s\n' 'TCPSocket 3310' 'TCPAddr 127.0.0.1' 'DatabaseDirectory /tmp/fixture' 'Foreground yes' > /tmp/clamd.conf
exec clamd --config-file=/tmp/clamd.conf
'@
$verify = @'
set -eo pipefail
cp -r /source/src /source/pom.xml .
mkdir -p /root/.m2
cp -r /cache/. /root/.m2/
for i in {1..60}; do
    if (exec 3<>/dev/tcp/127.0.0.1/3310 && echo nPING >&3 && grep -q PONG <&3) 2>/dev/null; then
        break
    fi
    if [ $i = 60 ]; then echo 'ClamAV did not respond to PING.' >&2; exit 1; fi
    sleep 1
done
mvn -o -B -ntp verify
reports=target/surefire-reports
grep -q 'name=.excelImportRequiresCleanVerdictsFromLiveClamAv.' $reports/TEST-*.xml
if grep -q '<skipped' $reports/TEST-*.xml; then
    echo 'Backend verification incomplete: skipped tests found.' >&2
    exit 1
fi
'@
try {
    $database = Invoke-VerificationDocker run --pull=never --rm -d --network none -e POSTGRES_DB=eduops_test -e POSTGRES_PASSWORD=postgres $DbImage
    $shared = "container:$database"
    $scanner = Invoke-VerificationDocker run --pull=never --rm -d --network $shared --entrypoint sh -e "MARKER_HEX=$hex" $ClamImage -ec $startScanner.Replace("`r", '')
    Invoke-VerificationDocker exec $database sh -ec 'for i in $(seq 1 60); do pg_isready -q -h 127.0.0.1 -U postgres -d eduops_test && exit 0; sleep 1; done; exit 1'
    Invoke-VerificationDocker exec $database psql -U postgres -d eduops_test -v ON_ERROR_STOP=1 -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
    Invoke-VerificationDocker run --pull=never --rm --network $shared -e EDUOPS_TEST_CLAMAV_HOST=127.0.0.1 -v "${backend}:/source:ro" -v "${MavenCache}:/cache:ro" -w /work $maven bash -c $verify.Replace("`r", '')
    Write-Output 'Backend verification passed with live ClamAV and no skipped tests.'
} finally {
    if ($scanner) { docker stop -t 3 $scanner | Out-Null }
    if ($database) { docker stop -t 3 $database | Out-Null }
}
