# Only browser checks publish a port, on loopback.
[CmdletBinding()]
param([string]$AppImage='eduops-app:qa-v51', [string]$WebImage='eduops-web:qa-v51',
      [string]$BaoImage='eduops-bao:review-v51-p1', [string]$ClamImage='clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd',
      [string]$DbImage='postgres:17-bookworm', [switch]$Monitoring, [switch]$MigrationReview, [switch]$RestoreReview,
      [switch]$BrowserReview, [switch]$HttpsReview, [switch]$QuickSession, [switch]$RoleReview,
      [switch]$BusinessReview, [switch]$PaymentReview, [switch]$TaxReview, [switch]$RenewalReview, [switch]$ApiOnly,
      [switch]$RollbackReview,
      [ValidateNotNullOrEmpty()][string]$AfterWorkloadDbImage,
      [ValidateNotNullOrEmpty()][string]$RestoreSourceImage='eduops-db:review-v51-1216',
      [ValidateNotNullOrEmpty()][string]$GrafanaImage='eduops-grafana:review-v51-1215')
$ErrorActionPreference = 'Stop'
if ($AfterWorkloadDbImage -and (!$ApiOnly -or !($TaxReview -or $RenewalReview) -or $Monitoring)) {
    throw 'AfterWorkloadDbImage requires an API-only tax or renewal review.'
}
if ($RollbackReview -and ($Monitoring -or $MigrationReview -or $RestoreReview -or $BrowserReview -or $HttpsReview -or $QuickSession -or $RoleReview -or $BusinessReview -or $PaymentReview -or $TaxReview -or $RenewalReview -or $ApiOnly)) {
    throw 'Run RollbackReview separately.'
}
if ($ApiOnly -and !($RestoreReview -or $TaxReview -or $RenewalReview -or $PaymentReview -or $BusinessReview -or $RoleReview)) {
    throw 'ApiOnly requires a restore, role, business, payment, tax or renewal review.'
}
if ($PSBoundParameters.ContainsKey('GrafanaImage') -and !$Monitoring) {
    throw 'GrafanaImage requires Monitoring.'
}
if ($RenewalReview) {
    if ($RoleReview -or $BusinessReview -or $PaymentReview -or $TaxReview) { throw 'Run RenewalReview separately.' }
    $RoleReview = $true
}
if ($TaxReview) {
    if ($PaymentReview) { throw 'Run TaxReview separately.' }
    $PaymentReview = $true
}
if ($PaymentReview) {
    if ($BusinessReview -or $RoleReview) { throw 'Run PaymentReview separately.' }
    $BusinessReview = $true
}
if ($BusinessReview) { $RoleReview = $true }
if ($RoleReview) {
    if ($QuickSession -or $HttpsReview -or $BrowserReview -or $MigrationReview) { throw 'Run RoleReview separately.' }
    if (!$ApiOnly) { $HttpsReview = $true }
}
if ($QuickSession -and !$HttpsReview) { throw 'QuickSession requires HttpsReview.' }
if ($HttpsReview) { $BrowserReview = $true }
if ($BrowserReview) { $MigrationReview = $true }
if ($RestoreReview) {
    $restoreWorkload = $ApiOnly -and ($TaxReview -or $RenewalReview)
    if ($MigrationReview -or $Monitoring -or ($RoleReview -and !$restoreWorkload)) {
        throw 'RestoreReview supports only standalone checks or API-only tax or renewal checks.'
    }
    $MigrationReview = !$ApiOnly
}
function Invoke-ImageCheck {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) failed (exit $LASTEXITCODE)." }
}
function Remove-DrillVolume([string]$Volume) {
    # docker stop can return before --rm releases a volume on Docker Desktop.
    $ErrorActionPreference = 'Continue'
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        $result = docker volume rm $Volume 2>&1
        if ($LASTEXITCODE -eq 0) { return }
        if ("$result" -notmatch 'volume is in use') { break }
        Start-Sleep -Milliseconds 500
    }
    throw "Failed to remove drill volume $Volume. $result"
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
function Test-DatabaseAccess([string]$Container) {
    $check = Invoke-ImageCheck exec $Container psql -U postgres -d eduops -XAt -c "SELECT max(version::int),has_schema_privilege('edu_app','edu','CREATE') FROM edu.flyway_schema_history WHERE success AND version IS NOT NULL"
    if ($check -ne '53|f') { throw 'Unexpected schema version or runtime DDL grant.' }
    $grants = Invoke-ImageCheck exec -e PGPASSWORD=fixture-runtime $Container psql -h 127.0.0.1 -U edu_app -d eduops -XAt -v ON_ERROR_STOP=1 -c $permissionSql
    if ($grants -ne 't') { throw 'Unexpected runtime or migration privileges.' }
}
function Test-AppReady([string]$app) {
    $ready = $false
    for ($i=0; $i -lt 60; $i++) {
        docker exec $app curl -fs --max-time 3 http://127.0.0.1:8081/actuator/health/readiness | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        if ((Invoke-ImageCheck inspect -f '{{.State.Running}}' $app) -ne 'true') { break }
        Start-Sleep -Seconds 2
    }
    if (!$ready) { throw 'Readiness failed.' }
    Invoke-ImageCheck exec $app sh -ec 'curl -fs http://web:8080/ | grep -q /assets/; curl -fs http://web:8080/api/auth/csrf | grep -q token'
}
function Restore-CheckedDatabase([string]$Source, [string]$Destination, [string[]]$Tables,
                                 [string[]]$Checks, [switch]$FromArchive, [string]$Physical) {
    # Only compare counts and digests outside the isolated databases.
    $parts = foreach ($table in $Tables) {
        @"
SELECT '$table', count(*),
       encode(sha256(convert_to(COALESCE(string_agg(row_data, E'\n'
           ORDER BY convert_to(row_data, 'UTF8')), ''), 'UTF8')), 'hex')
FROM (SELECT to_jsonb(t)::text AS row_data FROM edu.$table t) rows_for_digest
"@
    }
    $query = "SET TIME ZONE 'UTC'; " + ($parts -join ' UNION ALL ') + ' ORDER BY 1'
    $psqlArgs = @('psql','-U','postgres','-d','eduops','-XqAt','-v','ON_ERROR_STOP=1','-c')
    if (!$Physical) { Invoke-ImageCheck exec $Destination bash -ec $setup.Replace("`r",'') }
    $before = @(Invoke-ImageCheck exec $Source @psqlArgs $query)
    if ($Physical) {
        Invoke-ImageCheck exec $Destination bash /payment-pitr.sh restore $Physical
    } elseif ($FromArchive) {
        Invoke-ImageCheck exec -e PGPASSWORD=fixture-only $Destination pg_dump -U postgres -h restored-db -Fc -f /drill/payment.dump eduops
        Invoke-ImageCheck exec $Destination pg_restore -U postgres --exit-on-error --single-transaction -d eduops /drill/payment.dump
    } else {
        Invoke-ImageCheck exec $Destination bash -ec 'set -o pipefail; PGPASSWORD=fixture-only pg_dump -U postgres -h app -Fc eduops | pg_restore -U postgres --exit-on-error --single-transaction -d eduops'
    }
    Test-DatabaseAccess $Destination
    $after = @(Invoke-ImageCheck exec $Destination @psqlArgs $query)
    if ($before.Count -ne $Tables.Count -or (Compare-Object $before $after -CaseSensitive)) {
        throw 'Workload table counts or row digests changed after logical restore.'
    }
    foreach ($sql in $Checks) {
        if ((Invoke-ImageCheck exec $Destination @psqlArgs $sql) -ne 't') {
            throw 'Restored workload or audit history failed validation.'
        }
    }
    Write-Output "Restored workload and audit verified across $($Tables.Count) tables."
}
function Test-RecoveredPayment([string]$recovered, [string]$DbHost, [string]$LedgerSql,
                               [string]$Stage='recovered-payment', [string]$FollowupSql) {
    $recoveredOptions = $common -replace 'jdbc:postgresql://127\.0\.0\.1:', "jdbc:postgresql://${DbHost}:"
    $recoveredApp = Invoke-ImageCheck run @recoveredOptions -d $AppImage
    try {
        Test-AppReady $recoveredApp
        if ((Invoke-ImageCheck exec $recovered @psqlArgs $sessions) -ne 't') {
            throw 'No application session on recovery database.'
        }
        Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_payment.py:/check_payment.py:ro" $clientImage -B /check.py $Stage
        if ($FollowupSql) {
            if ((Invoke-ImageCheck exec $recovered @psqlArgs $FollowupSql) -ne 't') {
                throw "Follow-up submission or audit mismatch on $DbHost."
            }
            Write-Output "Follow-up submission and audit matched on $DbHost."
        }
        if ((Invoke-ImageCheck exec $recovered @psqlArgs $LedgerSql) -ne 't') {
            throw "Payment ledger or audit changed after retries on $DbHost."
        }
        Write-Output "Payment ledger and audit matched after retries on $DbHost."
    } finally {
        docker stop -t 3 $recoveredApp | Out-Null
    }
}
function Test-WorkloadRestore([string]$CheckSql, [string[]]$Tables) {
    if ($RestoreReview) { $Tables += 'organization' }
    $psqlArgs = @('psql','-U','postgres','-d','eduops','-XqAt','-v','ON_ERROR_STOP=1','-c')
    $target = $recovered = $physical = $repo = $second = $nextRepo = $null
    try {
        $backupOptions = @()
        $pgOptions = @()
        if ($TaxReview) {
            $repo = Invoke-ImageCheck volume create
            $drill = "${PSScriptRoot}/recovery/payment-pitr.sh:/payment-pitr.sh:ro"
            $backupOptions = @('-v',"${repo}:/backup",'-v',$drill,'-v',"${PSScriptRoot}/pgbackrest.conf.example:/template.conf:ro")
            $pgOptions = @('postgres','-c','archive_mode=on','-c','archive_command=pgbackrest --config=/backup/drill.conf --stanza=eduops archive-push %p')
        }
        $target = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias restored-db -v /drill -v /run/eduops-secrets -e POSTGRES_PASSWORD=fixture-only @backupOptions $AfterWorkloadDbImage @pgOptions
        Restore-CheckedDatabase $db $target $Tables $CheckSql
        if ($TaxReview) { Invoke-ImageCheck exec $target bash /payment-pitr.sh backup }
        $restoredOptions = $common -replace 'jdbc:postgresql://127\.0\.0\.1:', 'jdbc:postgresql://restored-db:'
        $restoredApp = Invoke-ImageCheck run @restoredOptions -d $AppImage
        try {
            Test-AppReady $restoredApp
            $sessions = "SELECT EXISTS (SELECT FROM pg_stat_activity WHERE datname='eduops' AND usename='edu_app' AND client_addr IS NOT NULL)"
            if ((Invoke-ImageCheck exec $target @psqlArgs $sessions) -ne 't') {
                throw 'No application session on restored database.'
            }
            Write-Output 'Restored database runtime session, readiness and Apache CSRF proxy passed.'
            if ($RenewalReview) {
                Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_renewals.py:/check_renewals.py:ro" $clientImage -B /check.py handover
                Write-Output 'Restored renewal assignments, dates and completion matched.'
            } else {
                Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_tax.py:/check_tax.py:ro" $clientImage -B /check.py restored-tax
                $approvalSql = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-restored-approval.sql"
                if ((Invoke-ImageCheck exec $target @psqlArgs $approvalSql) -ne 't') {
                    throw 'Restored payment approval, transitions or audit mismatch.'
                }
                Write-Output 'Restored payment approval, transitions and audit matched.'
                Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_payment.py:/check_payment.py:ro" -v "${PSScriptRoot}/check_tax.py:/check_tax.py:ro" $clientImage -B /check.py restored-transfers
                $transferSql = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-restored-transfers.sql"
                if ((Invoke-ImageCheck exec $target @psqlArgs $transferSql) -ne 't') {
                    throw 'Restored transfer ledger or audit mismatch.'
                }
                if ((Invoke-ImageCheck exec $target @psqlArgs $CheckSql) -ne 't') {
                    throw 'Existing tax ledger changed after restored transfers.'
                }
                Write-Output 'Restored partial and final transfers, reversals, audit and existing tax ledger passed.'
            }
        } finally {
            Invoke-ImageCheck stop -t 3 $restoredApp | Out-Null
        }
        if ($TaxReview) {
            $recovered = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias recovered-db -v /drill -v /run/eduops-secrets -e POSTGRES_PASSWORD=fixture-only $AfterWorkloadDbImage
            $Tables += @('payable','payment','payment_allocation')
            Restore-CheckedDatabase $target $recovered $Tables @($CheckSql,$transferSql) -FromArchive
            Test-RecoveredPayment $recovered 'recovered-db' $transferSql
            Invoke-ImageCheck exec $target bash /payment-pitr.sh point
            Invoke-ImageCheck stop -t 3 $recovered | Out-Null
            $recovered = $null
            $nextRepo = Invoke-ImageCheck volume create
            $physical = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias pitr-db -v "${repo}:/backup:ro" -v "${nextRepo}:/next" -v "${PSScriptRoot}/pgbackrest.conf.example:/template.conf:ro" -v $drill --entrypoint sleep $AfterWorkloadDbImage 1200
            Restore-CheckedDatabase $target $physical $Tables @($CheckSql,$transferSql) -Physical first
            Invoke-ImageCheck stop -t 3 $target | Out-Null
            $target = $null
            Invoke-ImageCheck exec $physical bash /payment-pitr.sh backup second
            $followupSql = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-followup-payment.sql"
            Test-RecoveredPayment $physical 'pitr-db' $transferSql 'promoted-payment' $followupSql
            Invoke-ImageCheck exec $physical bash /payment-pitr.sh point second
            $second = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias second-db -v "${nextRepo}:/next:ro" -v $drill --entrypoint sleep $AfterWorkloadDbImage 1200
            Restore-CheckedDatabase $physical $second $Tables @($CheckSql,$transferSql,$followupSql) -Physical second
            Test-RecoveredPayment $second 'second-db' $transferSql 'recovered-followup' $followupSql
        }
    } finally {
        if ($second) { docker stop -t 3 $second | Out-Null }
        if ($physical) { docker stop -t 3 $physical | Out-Null }
        if ($recovered) { docker stop -t 3 $recovered | Out-Null }
        if ($target) { docker stop -t 3 $target | Out-Null }
        if ($repo) { Remove-DrillVolume $repo }
        if ($nextRepo) { Remove-DrillVolume $nextRepo }
    }
}
$network = $db = $bao = $web = $app = $scanner = $holder = $sourceDb = $null
$batchVolume = $historyVolume = $browserNetwork = $tlsVolume = $null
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
    $migrationOptions = $common
    if ($RestoreReview) {
        $sourceDb = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias source-db -v /drill -v /run/eduops-secrets -e POSTGRES_PASSWORD=fixture-only $RestoreSourceImage
        Invoke-ImageCheck exec $sourceDb bash -ec $setup.Replace("`r",'')
        $migrationOptions = $common -replace 'jdbc:postgresql://127\.0\.0\.1:', 'jdbc:postgresql://source-db:'
    }
    Invoke-ImageCheck run @migrationOptions -e SPRING_DATASOURCE_USERNAME=edu_migrate -e 'SPRING_FLYWAY_INIT_SQLS=SET ROLE edu_owner' -e SPRING_FLYWAY_ENABLED=true $AppImage --eduops.cli.migrate-only=true --eduops.bao.enabled=false --eduops.payee.secure.enabled=false --management.endpoint.health.group.readiness.include=readinessState,db,clamav
    if ($RestoreReview) {
        $seedSql = [IO.File]::ReadAllText("$PSScriptRoot/restore-organizations.sql")
        Invoke-ImageCheck exec $sourceDb psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -c $seedSql
        $names = 'SELECT name FROM edu.organization ORDER BY name,id'
        $before = Invoke-ImageCheck exec $sourceDb psql -U postgres -d eduops -XAt -c $names
        Invoke-ImageCheck exec $db bash -ec 'set -o pipefail; PGPASSWORD=fixture-only pg_dump -U postgres -h source-db -Fc eduops | pg_restore -U postgres --exit-on-error --single-transaction -d eduops'
        $after = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -c $names
        if ($before.Count -ne 27 -or (Compare-Object $before $after -SyncWindow 0 -CaseSensitive)) { throw 'Restored order differs.' }
    }
    $permissionSql = [IO.File]::ReadAllText("$PSScriptRoot/check-runtime-grants.sql")
    Test-DatabaseAccess $db
    if ($RestoreReview) {
        foreach ($privilege in 'NONE','INSERT','UPDATE') {
            $grant = if ($privilege -ne 'NONE') { "GRANT $privilege (description) ON edu.flyway_schema_history TO edu_app;" }
            $probe = @"
BEGIN;
$grant
SET LOCAL SESSION AUTHORIZATION edu_app;
$permissionSql
ROLLBACK;
"@
            $result = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XqAt -v ON_ERROR_STOP=1 -c $probe
            $expected = if ($privilege -eq 'NONE') { 't' } else { 'f' }
            if ($result -ne $expected) { throw "Unexpected Flyway column privilege result: $privilege" }
        }
        Write-Output 'Flyway column privilege rejection checks passed.'
    }
    Write-Output 'V53 database roles and runtime permissions passed.'
    Invoke-ImageCheck exec $db bash -ec 'cd /run/eduops-secrets; printf fixture-runtime >spring.datasource.password; cp /drill/ca.crt bao-ca.crt; cp /drill/credentials/* .; chown 10001:10001 . ./*; chmod 700 .; chmod 600 ./*'
    if ($RollbackReview) {
        python -IB "$PSScriptRoot/recovery/rollback.py" $db $holder $network
        if ($LASTEXITCODE) { throw 'Rollback rehearsal failed.' }
        return
    }
    $clientImage = $AppImage
    if ($ApiOnly) {
        # Keep Python and fixture data out of the standard application container.
        $clientImage = 'python:3.12-bookworm'
        $batchVolume = Invoke-ImageCheck volume create
        $fixture = @('--rm','--pull=never','--read-only','--cap-drop','ALL','--security-opt','no-new-privileges:true',
            '--entrypoint','python3','-v',"${PSScriptRoot}/check-migration.py:/check.py:ro",'-v',"${batchVolume}:/batch")
    } elseif ($MigrationReview) {
        $batchVolume = Invoke-ImageCheck volume create
        $historyVolume = Invoke-ImageCheck volume create
        $fixture = @('--rm','--pull=never','--user','0','--entrypoint','python3',
            '-v',"${PSScriptRoot}/../migration/tests:/tests:ro",
            '-v',"${PSScriptRoot}/check-migration.py:/check.py:ro",'-v',"${batchVolume}:/batch")
        Invoke-ImageCheck run @fixture --network none -v "${historyVolume}:/batch/history" $AppImage -B /check.py prepare
        $common += @('-e','EDUOPS_MIGRATION_ROOT=/srv/eduops-review','-v',"${batchVolume}:/srv/eduops-review:ro",
                     '-v',"${historyVolume}:/srv/eduops-review/history:rw")
    }
    if ($QuickSession) { $common += @('-e','SERVER_SERVLET_SESSION_TIMEOUT=1m') }
    if ($RenewalReview) {
        $common += @('-e','EDUOPS_PLATFORM_RENEWAL_ENABLED=true','-e','EDUOPS_PLATFORM_RENEWAL_CRON=*/3 * * * * *')
    }
    if ($PaymentReview) { $common += @('-e','EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS=fixture-v27') }
    $app = Invoke-ImageCheck run @common -d $AppImage
    if ($BrowserReview) {
        $browserNetwork = Invoke-ImageCheck network create "eduops-browser-$([guid]::NewGuid().ToString('N'))"
        $webOptions = @('--rm','--pull=never','-d','--network',$browserNetwork)
        $scheme = 'http'
        $port = 8080
        $tlsArgs = @()
        if ($HttpsReview) {
            $scheme = 'https'
            $port = 8443
            $tlsVolume = Invoke-ImageCheck volume create
            $generate = 'set -eu; umask 077; openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=127.0.0.1 -addext subjectAltName=IP:127.0.0.1 -keyout /qa-tls/web.key -out /qa-tls/web.crt 2>/dev/null; openssl x509 -in /qa-tls/web.crt -outform DER | openssl base64 -A'
            $cert = Invoke-ImageCheck run --rm --pull=never --network none -v "${tlsVolume}:/qa-tls" --entrypoint sh $DbImage -ec $generate
            $tlsArgs = @($cert, $(if ($QuickSession) { 60 } else { 900 }))
            $web = Invoke-ImageCheck run @webOptions -p 127.0.0.1::8443 -v "${tlsVolume}:/qa-tls:ro" -v "${PSScriptRoot}/https-review.conf:/qa.conf:ro" $WebImage httpd-foreground -c 'Include /qa.conf'
        } else {
            $web = Invoke-ImageCheck run @webOptions -p 127.0.0.1::8080 $WebImage
        }
        Invoke-ImageCheck network connect --alias web $network $web
        $origin = Invoke-ImageCheck port $web "$port/tcp"
        if ($origin -notmatch '^127\.0\.0\.1:\d+$') { throw 'Expected a loopback port.' }
    } else {
        $web = Invoke-ImageCheck run --rm --pull=never -d --network $network --network-alias web $WebImage
    }
    Invoke-ImageCheck exec $web httpd -t
    Test-AppReady $app
    Write-Output 'V53 migration, runtime DDL restriction, readiness, Apache SPA and CSRF proxy passed.'
    if ($MigrationReview -or $ApiOnly) {
        if ($ApiOnly) {
            Invoke-ImageCheck exec $app sh -ec 'test ! -e /srv/eduops-review'
        } else {
            Invoke-ImageCheck exec $app sh -ec 'test ! -w /srv/eduops-review && test ! -w /srv/eduops-review/education.xlsx && test -w /srv/eduops-review/history'
        }
        $hash = (Invoke-ImageCheck exec $web htpasswd -nbB fixture review-only-qa | Select-Object -First 1).Split(':')[1]
        if ($hash -notmatch '^\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}$') { throw 'Fixture hash generation failed.' }
        $seed = "WITH u AS (INSERT INTO edu.employee_user (id,login_id,display_name,password_hash,active,must_change_password) VALUES (gen_random_uuid(),'reviewqa','Fixture','$hash',true,false) RETURNING id) INSERT INTO edu.user_role(user_id,role_code) SELECT id,'SUPER_ADMIN' FROM u"
        Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -c $seed
        if ($RestoreReview) {
            $json = Invoke-ImageCheck run @fixture --network $network $clientImage -B /check.py restored
            if (!$json) { throw 'Missing restored API responses.' }
            if ($ApiOnly) {
                Write-Output 'Restored organization API pagination, search and ordering passed.'
                if (!$restoreWorkload) { return }
            } else {
                $previousRows = $env:EDUOPS_RESTORED_ROWS
                $env:EDUOPS_RESTORED_ROWS = $json
                try {
                    Push-Location "$PSScriptRoot/../../frontend"
                    & npm.cmd run test:ci -- OrganizationMasterPanel.test.tsx --reporter=verbose
                    if ($LASTEXITCODE) { throw 'Restored organization panel failed.' }
                } finally {
                    Pop-Location
                    $env:EDUOPS_RESTORED_ROWS = $previousRows
                }
                return
            }
        }
        if ($RoleReview) {
            $accounts = "WITH u AS (INSERT INTO edu.employee_user (id,login_id,display_name,password_hash,active,must_change_password) SELECT gen_random_uuid(),lower(code)||'qa',code||' Fixture','$hash',true,false FROM edu.role WHERE code IN ('ADMIN','STAFF','VIEWER','FINANCE','APPROVER','AUDITOR') RETURNING id,login_id) INSERT INTO edu.user_role(user_id,role_code) SELECT u.id,r.code FROM u JOIN edu.role r ON u.login_id=lower(r.code)||'qa'"
            Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -c $accounts
            if ($RenewalReview) {
                $psql = @('exec',$db,'psql','-U','postgres','-d','eduops','-XqAt','-v','ON_ERROR_STOP=1')
                $seedContracts = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/renewal-fixtures.sql"
                Invoke-ImageCheck @psql -1 -c $seedContracts
                foreach ($phase in @('renewal','handover')) {
                    if ($phase -eq 'handover') {
                        Invoke-ImageCheck @psql -c "UPDATE edu.platform_contract SET owner_id=(SELECT id FROM edu.employee_user WHERE login_id='financeqa'), version=version+1 WHERE service_name='QA D07'"
                    }
                    $assigned = if ($phase -eq 'renewal') { 'staffqa' } else { 'financeqa' }
                    $ready = $false
                    for ($attempt=0; $attempt -lt 20; $attempt++) {
                        $seen = Invoke-ImageCheck @psql -c "SELECT count(*) FROM edu.task t JOIN edu.platform_contract p ON t.platform_contract_id=p.id JOIN edu.employee_user u ON t.owner_id=u.id WHERE p.service_name='QA D07' AND t.renewal_lead_days IN (7,30) AND u.login_id='$assigned'"
                        if ($seen -eq '2') { $ready = $true; break }
                        Start-Sleep -Seconds 1
                    }
                    if (!$ready) { throw "Scheduled renewal assignment failed at $phase." }
                    if ($ApiOnly) {
                        Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_renewals.py:/check_renewals.py:ro" $clientImage -B /check.py $phase
                        continue
                    }
                    node "$PSScriptRoot/check-browser.cjs" "https://$origin" $phase @tlsArgs
                    if ($LASTEXITCODE) { throw "Renewal browser checks failed at $phase." }
                }
                $checkRenewals = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-renewals.sql"
                $verified = Invoke-ImageCheck @psql -c $checkRenewals
                if ($verified -ne 't') { throw 'Unexpected renewal notices, owners, due dates or audit history.' }
                Write-Output 'Renewal schedule, checklist delivery, handover and audit passed.'
                if ($AfterWorkloadDbImage) {
                    Invoke-ImageCheck stop -t 3 $app | Out-Null
                    $app = $null
                    Test-WorkloadRestore $checkRenewals @('platform_contract','task','employee_user','audit_event')
                }
                return
            }
            $roleData = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/role-fixtures.sql"
            Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -1 -c $roleData
            if ($BusinessReview) {
                $businessData = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/business-fixtures.sql"
                Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -1 -c $businessData
                if ($PaymentReview) {
                    $paymentData = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/payment-fixtures.sql"
                    Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -1 -c $paymentData
                    if ($TaxReview) {
                        Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_tax.py:/check_tax.py:ro" $clientImage -B /check.py tax
                        $ledger = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-tax-ledger.sql"
                        $verified = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -v ON_ERROR_STOP=1 -c $ledger
                        if ($verified -ne 't') { throw 'Tax review ledger or audit mismatch.' }
                        Write-Output 'Tax ledger and audit matched.'
                        if ($AfterWorkloadDbImage) {
                            Invoke-ImageCheck stop -t 3 $app | Out-Null
                            $app = $null
                            Test-WorkloadRestore $ledger @('instructor_payment','instructor_payment_tax_review',
                                'instructor_payment_transition','instructor_transfer_confirmation',
                                'instructor_transfer_reversal','tax_remittance','instructor_remittance_event',
                                'employee_user','audit_event')
                        }
                        if ($ApiOnly) { return }
                        node "$PSScriptRoot/check-browser.cjs" "https://$origin" tax @tlsArgs
                        if ($LASTEXITCODE) { throw 'Tax browser checks failed.' }
                        return
                    }
                    Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_payment.py:/check_payment.py:ro" $clientImage -B /check.py payment
                    $ledger = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/check-payment-ledger.sql"
                    $verified = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -v ON_ERROR_STOP=1 -c $ledger
                    if ($verified -ne 't') { throw 'Payment ledger or audit mismatch.' }
                    Write-Output 'Payment ledger, transition history and audit matched.'
                    if ($ApiOnly) { return }
                    node "$PSScriptRoot/check-browser.cjs" "https://$origin" payment @tlsArgs
                    if ($LASTEXITCODE) { throw 'Payment browser checks failed.' }
                    return
                }
                Invoke-ImageCheck run @fixture --network $network -v "${PSScriptRoot}/check_business.py:/check_business.py:ro" $clientImage -B /check.py business
                $events = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -c "SELECT action || '=' || string_agg(actor_login_id,',' ORDER BY actor_login_id) FROM edu.audit_event WHERE action IN ('BOOK_ORDER_CREATE','BOOK_ORDER_UPDATE','INSTRUCTOR_CREATE','INSTRUCTOR_UPDATE','PLATFORM_CONTRACT_CREATE','PLATFORM_CONTRACT_UPDATE','INSTRUCTOR_PAYMENT_DRAFT_CREATE','INSTRUCTOR_PAYMENT_DRAFT_UPDATE') AND outcome='SUCCESS' GROUP BY action"
                $expected = @(
                    'BOOK_ORDER_CREATE=adminqa,financeqa,reviewqa,staffqa',
                    'BOOK_ORDER_UPDATE=adminqa,financeqa,reviewqa,staffqa',
                    'INSTRUCTOR_CREATE=adminqa,reviewqa,staffqa',
                    'INSTRUCTOR_UPDATE=adminqa,reviewqa,staffqa',
                    'PLATFORM_CONTRACT_CREATE=adminqa,reviewqa,staffqa',
                    'PLATFORM_CONTRACT_UPDATE=adminqa,reviewqa,staffqa',
                    'INSTRUCTOR_PAYMENT_DRAFT_CREATE=financeqa,reviewqa,staffqa',
                    'INSTRUCTOR_PAYMENT_DRAFT_UPDATE=financeqa,reviewqa'
                )
                if (Compare-Object $expected $events) { throw 'Unexpected business change audit history.' }
                Write-Output 'Role audit records matched all 25 business changes.'
                if ($ApiOnly) { return }
                node "$PSScriptRoot/check-browser.cjs" "https://$origin" business @tlsArgs
                if ($LASTEXITCODE) { throw 'Business role checks failed.' }
                return
            }
            Invoke-ImageCheck run @fixture --network $network $clientImage -B /check.py writes
            $actions = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -c "SELECT action FROM edu.audit_event WHERE action IN ('COURSE_RUN_CREATE','COURSE_RUN_UPDATE','COURSE_SESSION_CREATE','COURSE_SESSION_UPDATE','COURSE_SESSION_DELETE') AND outcome='SUCCESS' GROUP BY action HAVING count(*)=3 AND count(DISTINCT actor_login_id)=3 AND bool_and(actor_login_id IN ('reviewqa','adminqa','staffqa'))"
            if (@($actions).Count -ne 5) { throw 'Unexpected course write audit history.' }
            if (!$ApiOnly) {
                node "$PSScriptRoot/check-browser.cjs" "https://$origin" roles @tlsArgs
                if ($LASTEXITCODE) { throw 'Default role checks failed.' }
            }
            Invoke-ImageCheck exec $db psql -U postgres -d eduops -Xq -v ON_ERROR_STOP=1 -c "INSERT INTO edu.role_permission(role_code,resource,action) VALUES ('VIEWER','EXCEL_IMPORT','READ'),('VIEWER','EXCEL_IMPORT','EXECUTE')"
            if (!$ApiOnly) {
                node "$PSScriptRoot/check-browser.cjs" "https://$origin" extraGrant @tlsArgs
                if ($LASTEXITCODE) { throw 'Super admin restriction failed.' }
            }
            Invoke-ImageCheck run @fixture --network $network $clientImage -B /check.py grants
            Write-Output 'Course writes, audit and additional grant restrictions passed.'
            return
        }
        if ($BrowserReview) {
            foreach ($stage in @('decide','matched','missing','invalid')) {
                if ($stage -ne 'decide') {
                    Invoke-ImageCheck run @fixture --network none -v "${historyVolume}:/batch/history:ro" $AppImage -B /check.py $stage
                }
                node "$PSScriptRoot/check-browser.cjs" "${scheme}://$origin" $stage @tlsArgs
                if ($LASTEXITCODE) { throw "Browser review failed at $stage." }
            }
        } else {
            Invoke-ImageCheck run @fixture --network $network $AppImage -B /check.py verify
        }
        $audit = Invoke-ImageCheck exec $db psql -U postgres -d eduops -XAt -c "SELECT action FROM edu.audit_event WHERE actor_login_id='reviewqa' AND target_type='MIGRATION' AND action IN ('MIGRATION_APPROVE','MIGRATION_REJECT') AND outcome='SUCCESS' ORDER BY action"
        if (($audit -join ',') -ne 'MIGRATION_APPROVE,MIGRATION_REJECT') { throw 'Unexpected decision audit history.' }
        Write-Output 'Migration review permissions, decisions, conflict, comparison and audit passed.'
    }
    if ($Monitoring) {
        & "$PSScriptRoot/monitoring/check.ps1" -NetworkId $network -Database $db -Client $app -GrafanaImage $GrafanaImage
    }
} finally {
    foreach ($id in @($web,$app,$bao,$scanner,$db,$sourceDb,$holder)) {
        if ($id) { docker stop -t 3 $id | Out-Null }
    }
    if ($network) { docker network rm $network | Out-Null }
    if ($browserNetwork) { docker network rm $browserNetwork | Out-Null }
    foreach ($volume in @($tlsVolume,$historyVolume,$batchVolume)) {
        if ($volume) { Remove-DrillVolume $volume }
    }
    Pop-Location
}
