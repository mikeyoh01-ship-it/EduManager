#!/usr/bin/env bash
# Run only inside a disposable test container with a tmpfs at /mounted.
set -euo pipefail
work=$(mktemp -d)
cd "$work"
cp /preflight.sh /check-compose-preflight.py .
export PATH="$work:$PATH"
cat >docker <<'MOCK'
#!/bin/sh
echo hidden-fixture >&2
python3 -IB - "$@" <<'PY'
import json, os, sys
fault = os.getenv("FAULT")
migrate = "compose.migrate.yaml" in sys.argv
def mount(source, target, ro=True):
    return dict(type="bind", source=os.path.abspath(source), target=target, read_only=ro)
db = dict(volumes=[
    mount("/other" if fault == "backup" else "/mounted/pgbackrest", "/backup/pgbackrest", False),
    mount("secrets/pgbackrest.conf", "/etc/pgbackrest/pgbackrest.conf", fault != "config"),
])
env = dict(SPRING_DATASOURCE_USERNAME="edu_migrate", SPRING_FLYWAY_INIT_SQLS="SET ROLE edu_owner") if migrate else {}
if fault == "role" and not migrate:
    env["SPRING_DATASOURCE_USERNAME"] = "edu_migrate"
if fault == "review":
    env["EDUOPS_MIGRATION_ROOT"] = "/srv/eduops-review"
source = "secrets/migrate" if migrate and fault != "credentials" else "secrets/app"
app = dict(image="eduops-app:test", build={}, environment=env, read_only=fault != "write",
           cap_drop=["ALL"], security_opt=["no-new-privileges:true"],
           volumes=[mount(source, "/run/eduops-secrets", fault != "rw")])
print("hidden-fixture" if fault == "json" else json.dumps(dict(services=dict(app=app,db=db))))
PY
exit ${MOCK_COMPOSE_RESULT:-0}
MOCK
chmod +x docker
reject() {
    if bash preflight.sh >result 2>&1; then exit 1; fi
    grep -q "$1" result
    if grep -q 'hidden-fixture' result; then exit 1; fi
}
reject 'Missing or unreadable ops/docker/.env'
mkdir -p secrets/{app,migrate,bao-tls} /mounted/pgbackrest
printf 'BACKUP_DIR=/mounted\n' >.env
for f in db_admin grafana_admin monitor_password {app,migrate}/spring.datasource.password \
    app/eduops.bao.{encryption,decryption}-{role,secret}-id; do
    printf 'hidden-fixture-%s' "$f" >"secrets/$f"
done
printf 'repo1-cipher-type=aes-256-cbc\nrepo1-cipher-pass=hidden-fixture\n' >secrets/pgbackrest.conf
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=bao -addext subjectAltName=DNS:bao \
    -keyout secrets/bao-tls/server.key -out secrets/bao-tls/server.crt 2>/dev/null
cp secrets/bao-tls/server.crt secrets/bao-tls/ca.crt
cp secrets/bao-tls/server.crt secrets/app/bao-ca.crt
bash preflight.sh >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
for pair in 'db_admin app/spring.datasource.password' \
    'migrate/spring.datasource.password app/spring.datasource.password' \
    'app/eduops.bao.encryption-role-id app/eduops.bao.decryption-role-id' \
    'app/eduops.bao.encryption-secret-id app/eduops.bao.decryption-secret-id'; do
    read -r original copy <<<"$pair"
    printf '%s\r\n' "$(cat "secrets/$original")" >"secrets/$copy"
    reject 'Credential separation'
    printf 'hidden-fixture-%s' "$copy" >"secrets/$copy"
done
printf '  \n' >secrets/db_admin
reject 'Credential separation'
printf 'hidden-fixture-db_admin' >secrets/db_admin
MOCK_COMPOSE_RESULT=1 reject 'Check Docker Compose'
FAULT=json reject 'Invalid resolved Compose'
FAULT=backup reject 'Resolved backup mount'
FAULT=config reject 'Check pgBackRest configuration mount'
FAULT=credentials reject 'migrate: Check database credential'
FAULT=rw reject 'runtime: Check database credential'
FAULT=role reject 'runtime: Check database role'
FAULT=review reject 'standard app'
FAULT=write reject 'runtime restrictions'
printf 'export DB_PASSWORD = hidden-fixture\n' >>.env
reject 'Keep credentials out'
printf 'BACKUP_DIR=/mounted\n' >.env
printf 'DB_PASSWORD=hidden-fixture\nBAO_IMAGE=REPLACE_APPROVED_TAG\n' >>.env
reject 'Keep credentials out'
grep -q 'Resolve deployment placeholders' result
printf 'BACKUP_DIR=/tmp\n' >.env
reject 'Independent backup mount'
printf 'BACKUP_DIR=/mounted\n' >.env
openssl genrsa -out secrets/bao-tls/server.key 2048 2>/dev/null
reject 'certificate and server key'
echo 'Deployment prerequisite negative checks passed.'
