# Smoke-test locally built release images with synthetic data and no published ports.
[CmdletBinding()]
param([string]$AppImage='eduops-app:qa-v51', [string]$WebImage='eduops-web:qa-v51',
      [string]$BaoImage='eduops-bao:review-v51-p1', [string]$ClamImage='clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd',
      [string]$DbImage='postgres:17-bookworm')
$ErrorActionPreference = 'Stop'
function Invoke-ImageCheck {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}
$setup = @'
set -eu
umask 077
mkdir -p /drill/credentials /drill/transit
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost -addext subjectAltName=IP:127.0.0.1 -keyout /drill/server.key -out /drill/ca.crt 2>/dev/null
for i in $(seq 1 60); do
    if pg_isready -q -h 127.0.0.1 -U postgres; then break; fi
    sleep 1
done
psql -U postgres -Xq -v ON_ERROR_STOP=1 <<'SQL'
CREATE ROLE edu_owner NOLOGIN;
CREATE ROLE edu_migrate LOGIN NOINHERIT PASSWORD 'fixture-migration';
CREATE ROLE edu_app LOGIN PASSWORD 'fixture-runtime';
GRANT edu_owner TO edu_migrate;
CREATE DATABASE eduops OWNER edu_owner;
SQL
cd /run/eduops-secrets
printf fixture-migration >spring.datasource.password
chown 10001:10001 . spring.datasource.password
chmod 700 .
'@
$clam = @'
mkdir /tmp/fixture
echo 'EduOps.Test:0:*:4544554f50535f46495854555245' >/tmp/fixture/eduops.ndb
printf '%s\n' 'TCPSocket 3310' 'TCPAddr 127.0.0.1' 'DatabaseDirectory /tmp/fixture' 'Foreground yes' >/tmp/clamd.conf
exec clamd --config-file=/tmp/clamd.conf
'@
$network = $db = $bao = $web = $app = $scanner = $holder = $null
try {
    Push-Location $PSScriptRoot
    $base = @('compose','--env-file','.env.example','-f','compose.yaml','-f','compose.backup.yaml')
    Invoke-ImageCheck @base config --quiet
    Invoke-ImageCheck @base -f compose.migrate.yaml config --quiet
    $network = Invoke-ImageCheck network create --internal "eduops-check-$([guid]::NewGuid().ToString('N'))"
    $holder = Invoke-ImageCheck run --rm --pull=never -d --network none --user 0 -v /run/eduops-secrets --entrypoint sleep $AppImage 1200
    $db = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias app --volumes-from $holder -v /drill -e POSTGRES_INITDB_ARGS=--auth-host=scram-sha-256 -e POSTGRES_PASSWORD=fixture-only $DbImage
    $shared = "container:$db"
    Invoke-ImageCheck exec $db bash -ec $setup.Replace("`r",'')
    $scanner = Invoke-ImageCheck run --rm --pull=never -d --network $shared --entrypoint sh $ClamImage -ec $clam.Replace("`r",'')
    $bao = Invoke-ImageCheck run --rm --pull=never -d --network $shared --volumes-from $db --user 0 -v "${PSScriptRoot}/openbao.hcl:/template.hcl:ro" -v "${PSScriptRoot}/recovery/bao.sh:/bao.sh:ro" --entrypoint sh $BaoImage /bao.sh serve
    Invoke-ImageCheck exec $bao sh /bao.sh prepare
    $common = @('--rm','--pull=never','--network',$shared,'--read-only','--tmpfs','/tmp:mode=1777,size=256m',
        '--tmpfs','/var/lib/eduops/files:uid=10001,gid=10001,mode=0700','--cap-drop','ALL','--security-opt','no-new-privileges:true',
        '--volumes-from',"${holder}:ro",'-v',"${PSScriptRoot}/application-container.yml:/etc/eduops/application-container.yml:ro",
        '-e','SPRING_PROFILES_ACTIVE=prod,container','-e','SPRING_CONFIG_ADDITIONAL_LOCATION=file:/etc/eduops/',
        '-e','SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/eduops?currentSchema=edu',
        '-e','EDUOPS_BAO_URL=https://127.0.0.1:8200','-e','EDUOPS_CLAMAV_HOST=127.0.0.1')
    Invoke-ImageCheck run @common -e SPRING_DATASOURCE_USERNAME=edu_migrate -e 'SPRING_FLYWAY_INIT_SQLS=SET ROLE edu_owner' -e SPRING_FLYWAY_ENABLED=true $AppImage --eduops.cli.migrate-only=true --eduops.bao.enabled=false --eduops.payee.secure.enabled=false --management.endpoint.health.group.readiness.include=readinessState,db,clamav
    $check = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -c "SELECT max(version::int),has_schema_privilege('edu_app','edu','CREATE') FROM edu.flyway_schema_history WHERE success AND version IS NOT NULL"
    if ($check -ne '51|f') { throw 'Unexpected schema version or runtime DDL grant.' }
    Invoke-ImageCheck exec $db bash -ec 'cd /run/eduops-secrets; printf fixture-runtime >spring.datasource.password; cp /drill/ca.crt bao-ca.crt; cp /drill/credentials/* .; chown 10001:10001 . ./*; chmod 700 .; chmod 600 ./*'
    $app = Invoke-ImageCheck run @common -d $AppImage
    $web = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias web $WebImage
    Invoke-ImageCheck exec $web httpd -t
    $ready = $false
    for ($i=0; $i -lt 60; $i++) {
        docker exec $app curl -fs --max-time 3 http://127.0.0.1:8081/actuator/health/readiness | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        if ((Invoke-ImageCheck inspect -f '{{.State.Running}}' $app) -ne 'true') { break }
        Start-Sleep -Seconds 2
    }
    if (!$ready) { throw 'Readiness failed.' }
    Invoke-ImageCheck exec $app sh -ec 'curl -fs http://web:8080/ | grep -q /assets/; curl -fs http://web:8080/api/auth/csrf | grep -q token'
    Write-Output 'V51 migration, runtime DDL restriction, readiness, Apache SPA and CSRF proxy passed.'
} finally {
    foreach ($id in @($web,$app,$bao,$scanner,$db,$holder)) {
        if ($id) { docker stop -t 3 $id | Out-Null }
    }
    if ($network) { docker network rm $network | Out-Null }
    Pop-Location
}
