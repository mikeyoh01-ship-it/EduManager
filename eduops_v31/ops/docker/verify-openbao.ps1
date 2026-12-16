# Disposable, offline integration test. No production credentials or host ports.
[CmdletBinding()]
param([string]$BaoImage = 'eduops-bao:review-v51-p1', [string]$MavenCache = 'eduops-m2',
      [switch]$HalfCpu, [string]$DbImage = 'postgres:17-bookworm')
$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path (Join-Path $PSScriptRoot '../../backend')).Path
$database = $null
$server = $null
function Invoke-BaoTestDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}
$bootstrap = @'
set -eu
umask 077
mkdir /tmp/tls
export BAO_ADDR=https://127.0.0.1:8200 BAO_CACERT=/fixture/ca.crt
export BAO_TOKEN=$(cat /proc/sys/kernel/random/uuid)
bao server -dev -dev-no-store-token -dev-tls -dev-tls-cert-dir=/tmp/tls -dev-root-token-id=$BAO_TOKEN >/dev/null 2>&1 &
pid=$!
for i in $(seq 1 60); do
    kill -0 $pid
    for f in /tmp/tls/*ca*.pem; do
        if test -f $f; then cp $f /fixture/ca.crt; fi
    done
    if bao status >/dev/null 2>&1; then break; fi
    sleep 1
done
bao status >/dev/null
bao secrets enable transit
bao auth enable approle
for key in payee-account payee-holder attachment-dek; do
    bao write transit/keys/$key type=aes256-gcm96 >/dev/null
done
for op in encrypt decrypt; do
    for key in payee-account payee-holder attachment-dek; do
        printf 'path \042transit/%s/%s\042 { capabilities = [\042update\042] }\n' $op $key
    done | bao policy write $op -
    bao write auth/approle/role/$op token_policies=$op token_ttl=5m token_max_ttl=10m >/dev/null
    prefix=/fixture/eduops.bao.${op}ion
    bao read -field=role_id auth/approle/role/$op/role-id >$prefix-role-id
    bao write -field=secret_id -f auth/approle/role/$op/secret-id >$prefix-secret-id
done
touch /fixture/ready
while kill -0 $pid; do
    if test -f /fixture/rotate && ! test -f /fixture/rotated; then
        bao write -f transit/keys/payee-account/rotate >/dev/null
        touch /fixture/rotated
    fi
    if test -f /fixture/pause && ! test -f /fixture/resumed; then
        kill -STOP $pid
        touch /fixture/paused
        for n in $(seq 1 60); do
            if test -f /fixture/resume; then break; fi
            sleep 1
        done
        kill -CONT $pid
        touch /fixture/resumed
    fi
    sleep 0.2
done
'@
$test = @'
set -eu
cp -r /source/src /source/pom.xml .
mkdir -p /root/.m2
cp -r /cache/. /root/.m2/
mvn -o -B -ntp -Dtest=OpenBaoLiveIT test
grep -q 'name=.liveTransitRoundTrip.' target/surefire-reports/TEST-*.xml
grep -q 'name=.separatedRolesAndFieldBinding.' target/surefire-reports/TEST-*.xml
grep -q 'name=.concurrentAttachmentKeys.' target/surefire-reports/TEST-*.xml
if grep -q '<skipped' target/surefire-reports/TEST-*.xml; then exit 1; fi
'@
try {
    Invoke-BaoTestDocker volume inspect --format '{{.Name}}' $MavenCache | Out-Null
    $database = Invoke-BaoTestDocker run --pull=never --rm -d --network none -e POSTGRES_DB=eduops_test -e POSTGRES_PASSWORD=postgres $DbImage
    $shared = "container:$database"
    $server = Invoke-BaoTestDocker run --pull=never --rm -d --network $shared --user 0 -v /fixture --entrypoint sh $BaoImage -ec $bootstrap.Replace("`r", '')
    Invoke-BaoTestDocker exec $server sh -ec 'for i in $(seq 1 80); do test -f /fixture/ready && exit 0; sleep 1; done; exit 1'
    # The temporary initialization server accepts socket connections before the final TCP server starts.
    Invoke-BaoTestDocker exec $database sh -ec 'for i in $(seq 1 90); do pg_isready -q -h 127.0.0.1 -U postgres -d eduops_test && exit 0; sleep 1; done; exit 1'
    Invoke-BaoTestDocker exec $database psql -U postgres -d eduops_test -v ON_ERROR_STOP=1 -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
    $limits = @()
    if ($HalfCpu) { $limits = @('--cpus=0.5') }
    Invoke-BaoTestDocker run @limits --pull=never --rm --network $shared --volumes-from $server -v "${backend}:/source:ro" -v "${MavenCache}:/cache:ro" -w /work maven:3.9-eclipse-temurin-21 bash -ec $test.Replace("`r", '')
    Write-Output 'OpenBao Transit integration passed.'
} finally {
    if ($server) { docker stop -t 2 $server | Out-Null }
    if ($database) { docker stop -t 2 $database | Out-Null }
}
