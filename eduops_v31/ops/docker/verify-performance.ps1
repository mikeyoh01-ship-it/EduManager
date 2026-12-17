# Isolated HTTP load check. No published ports, host database or production credentials.
[CmdletBinding()]
param([string]$MavenCache = 'eduops-m2', [string]$DbImage = 'postgres:17-bookworm')
$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path (Join-Path $PSScriptRoot '../../backend')).Path
$database = $null

function Invoke-PerformanceDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}

$verify = @'
set -eo pipefail
cp -r /source/src /source/pom.xml .
mkdir -p /root/.m2
cp -r /cache/. /root/.m2/
mvn -o -B -ntp -Dtest=GridPerformanceIT -DargLine=-Xmx512m test
grep -q ' tests=.1.' target/surefire-reports/TEST-*GridPerformanceIT.xml
grep -q ' skipped=.0.' target/surefire-reports/TEST-*GridPerformanceIT.xml
'@
try {
    Invoke-PerformanceDocker volume inspect --format '{{.Name}}' $MavenCache | Out-Null
    $database = Invoke-PerformanceDocker run --rm --pull=never -d --network none -e POSTGRES_DB=eduops_perf -e POSTGRES_PASSWORD=postgres $DbImage
    Invoke-PerformanceDocker exec $database sh -ec 'for i in $(seq 1 60); do pg_isready -q -h 127.0.0.1 -U postgres -d eduops_perf && exit 0; sleep 1; done; exit 1'
    Invoke-PerformanceDocker exec $database psql -U postgres -d eduops_perf -v ON_ERROR_STOP=1 -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
    Invoke-PerformanceDocker run --rm --pull=never --network "container:$database" -w /work `
        -e EDUOPS_PERFORMANCE_TEST=isolated -e 'EDUOPS_TEST_DB_URL=jdbc:postgresql://127.0.0.1:5432/eduops_perf?currentSchema=edu' `
        -v "${backend}:/source:ro" -v "${MavenCache}:/cache:ro" maven:3.9-eclipse-temurin-21 bash -c $verify.Replace("`r", '')
} finally {
    if ($database) { docker stop -t 3 $database | Out-Null }
}
