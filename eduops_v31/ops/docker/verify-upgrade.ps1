# Offline V48 -> V51 upgrade check. Never connects to a host database.
$ErrorActionPreference = 'Stop'
$migrations = (Resolve-Path (Join-Path $PSScriptRoot '../../backend/src/main/resources/db/migration')).Path
$checks = (Resolve-Path (Join-Path $PSScriptRoot '../migration')).Path
$check = @'
set -eu
for i in {1..60}; do
    if pg_isready -q -U postgres -h 127.0.0.1; then break; fi
    sleep 1
done
export PGUSER=postgres PGDATABASE=eduops_book_import_test
psql -Xq -v ON_ERROR_STOP=1 -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
for version in {1..48}; do
    psql -Xq -v ON_ERROR_STOP=1 -f /migrations/V${version}__*.sql
done
psql -Xq -v ON_ERROR_STOP=1 -f /checks/tests/upgrade-v48-v51.sql
# The upgrade fixture rolls back, including V49..V51. Apply them again to a clean V48.
for version in {49..51}; do
    psql -Xq -v ON_ERROR_STOP=1 -f /migrations/V${version}__*.sql
done
bash /checks/tests/book-payments.sh
'@
$database = docker run --pull=never --rm -d --network none -e POSTGRES_DB=eduops_book_import_test -e POSTGRES_PASSWORD=postgres `
    -v "${migrations}:/migrations:ro" -v "${checks}:/checks:ro" postgres:17-bookworm
if ($LASTEXITCODE -ne 0) { throw 'Cannot start the upgrade test database.' }
try {
    docker exec $database bash -ec $check.Replace("`r", '')
    if ($LASTEXITCODE -ne 0) { throw 'Upgrade verification failed.' }
    Write-Output 'V48 -> V51 upgrade verification passed.'
} finally {
    docker stop -t 3 $database | Out-Null
}
