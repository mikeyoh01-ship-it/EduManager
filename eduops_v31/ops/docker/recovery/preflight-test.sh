#!/usr/bin/env bash
# Run only inside a disposable test container with a tmpfs at /mounted.
set -euo pipefail
work=$(mktemp -d)
cd "$work"
cp /preflight.sh /check-repository.awk /check-compose-preflight.py .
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
db = dict(image="eduops-db-noble:test", build=dict(dockerfile="ops/docker/Dockerfile.db-noble"), volumes=[
    dict(type="volume", source="pgdata", target="/var/lib/postgresql/data"),
    mount("/other" if fault == "backup" else "/mounted/pgbackrest-noble", "/backup/pgbackrest", False),
    mount("secrets/pgbackrest.conf", "/etc/pgbackrest/pgbackrest.conf", fault != "config"),
])
env = dict(SPRING_DATASOURCE_USERNAME="edu_migrate", SPRING_FLYWAY_INIT_SQLS="SET ROLE edu_owner") if migrate else {}
env["EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS"] = os.getenv("TEST_VERSIONS", "")
if fault == "role" and not migrate:
    env["SPRING_DATASOURCE_USERNAME"] = "edu_migrate"
if fault == "review":
    env["EDUOPS_MIGRATION_ROOT"] = "/srv/eduops-review"
source = "secrets/migrate" if migrate and fault != "credentials" else "secrets/app"
app = dict(image="eduops-app:test", build={}, environment=env, read_only=fault != "write",
           cap_drop=["ALL"], security_opt=["no-new-privileges:true"],
           volumes=[mount(source, "/run/eduops-secrets", fault != "rw")])
def published(host, target):
    return dict(host_ip="127.0.0.1", published=str(host), target=target, protocol="tcp")
db["networks"] = {"data": None}
if fault != "db-privileges":
    db["security_opt"] = ["no-new-privileges:true"]
db["environment"] = dict(POSTGRES_PASSWORD_FILE="/run/secrets/db_admin",
                         POSTGRES_INITDB_ARGS="--auth-local=peer --auth-host=scram-sha-256",
                         POSTGRES_HOST_AUTH_METHOD="scram-sha-256")
if fault == "db-local":
    del db["environment"]["POSTGRES_INITDB_ARGS"]
if fault == "db-host":
    db["environment"]["POSTGRES_HOST_AUTH_METHOD"] = "trust"
if fault == "db-password":
    db["environment"]["POSTGRES_PASSWORD"] = "hidden-fixture"
app["networks"] = {"data": None, "edge": None, "metrics": None, "transit": None}
bao = dict(networks={"transit": None}, environment={"BAO_ADDR": "https://bao:8200", "BAO_CACERT": "/openbao/tls/ca.crt"},
           volumes=[mount("secrets/bao-tls", "/openbao/tls"), mount("openbao.hcl", "/openbao/config/openbao.hcl")])
services = dict(app=app, db=db, bao=bao, web=dict(ports=[published(18080, 8080)]),
                grafana=dict(ports=[published(13000, 3000)]))
networks = {name: {"internal": True} for name in ("data", "edge", "metrics", "transit")}
if fault == "extra-transit":
    services["web"]["networks"] = {"transit": None}
if fault == "missing-transit":
    del app["networks"]["transit"]
if fault == "public-transit":
    networks["transit"]["internal"] = False
if fault == "shared-bao":
    bao["networks"] = {"data": None}
if fault == "database-port" and migrate:
    db["ports"] = [published(5432, 5432)]
if fault == "public-web":
    services["web"]["ports"][0]["host_ip"] = "0.0.0.0"
if fault == "extra-port":
    services["grafana"]["ports"].append(published(13001, 3000))
if fault == "host":
    app["network_mode"] = "host"
if fault == "bridge":
    bao["networks"]["updates"] = None
if fault == "external":
    networks["data"]["internal"] = False
if fault == "bao-http":
    bao["environment"]["BAO_ADDR"] = "http://bao:8200"
if fault == "bao-write":
    bao["volumes"][0]["read_only"] = False
config = dict(services=services, networks=networks, name="eduops",
              volumes={"pgdata": {"name": "eduops_pgdata" if fault == "legacy" else "eduops_pgdata_noble"}})
if fault == "variant":
    db["image"] = "eduops-db-bookworm:test"
if "compose.alerts.yaml" in sys.argv:
    config["secrets"] = {"alert_webhook": dict(file=os.path.abspath("secrets/alert_webhook"))}
    services["alertmanager"] = dict(
        networks={"metrics": None, "notifications": None},
        volumes=[mount("monitoring/alertmanager.yml", "/etc/alertmanager/alertmanager.yml")],
        secrets=[dict(source="alert_webhook", target="/run/secrets/alert_webhook")])
    services["prometheus"] = dict(volumes=[
        mount("monitoring/targets.json", "/etc/prometheus/alertmanagers/targets.json", fault != "alert-mount")])
    webhook = services["alertmanager"]["secrets"][0]
    if fault == "alert-shared-network":
        services["prometheus"]["networks"] = {"notifications": None}
    if fault == "alert-shared-secret":
        services["prometheus"]["secrets"] = [dict(webhook, target="other")]
    if fault == "alert-duplicate":
        services["alertmanager"]["secrets"].append(dict(webhook, target="other"))
    if fault == "alert-short-target":
        webhook["target"] = "alert_webhook"
    if fault in ("alert-alias", "alert-config", "alert-unrelated"):
        kind = "configs" if fault == "alert-config" else "secrets"
        path = "secrets/monitor_password" if fault == "alert-unrelated" else "secrets/alert_webhook"
        config.setdefault(kind, {})["other"] = dict(file=os.path.abspath(path))
        services["prometheus"][kind] = [dict(source="other", target="/other")]
    if fault in ("alert-bind", "alert-directory"):
        path = "secrets" if fault == "alert-directory" else "secrets/alert_webhook"
        services["prometheus"]["volumes"].append(mount(path, "/other"))
print("hidden-fixture" if fault == "json" else json.dumps(config))
PY
exit ${MOCK_COMPOSE_RESULT:-0}
MOCK
chmod +x docker
reject() {
    if bash preflight.sh "${@:2}" >result 2>&1; then exit 1; fi
    grep -q "$1" result
    if grep -q 'hidden-fixture' result; then exit 1; fi
}
reject 'Missing or unreadable ops/docker/.env'
mkdir -p secrets/{app,migrate,bao-tls} /mounted/pgbackrest-noble
for file in openbao.hcl application-container.yml prometheus.yml eduops.rules.yml; do
    printf 'fixture\n' >"$file"
done
printf 'DB_VARIANT=noble\nBACKUP_DIR=/mounted\n' >.env
for f in db_admin grafana_admin monitor_password {app,migrate}/spring.datasource.password \
    app/eduops.bao.{encryption,decryption}-{role,secret}-id; do
    printf 'hidden-fixture-%s' "$f" >"secrets/$f"
done
printf '[global]\nrepo1-cipher-type=aes-256-cbc\nrepo1-cipher-pass=hidden-fixture\n' >secrets/pgbackrest.conf
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=bao -addext subjectAltName=DNS:bao \
    -keyout secrets/bao-tls/server.key -out secrets/bao-tls/server.crt 2>/dev/null
cp secrets/bao-tls/server.crt secrets/bao-tls/ca.crt
cp secrets/bao-tls/server.crt secrets/app/bao-ca.crt
bash preflight.sh >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
config=secrets/pgbackrest.conf
cp "$config" valid.conf
for invalid in 'repo1-cipher-type=none' 'repo1-cipher-pass=hidden-fixture'; do
    cp valid.conf "$config"
    printf '%s\n' "$invalid" >>"$config"
    reject 'Check repository encryption settings'
done
for edit in 's/global/eduops/' 's/hidden-fixture/REPLACE_hidden-fixture/' 's/hidden-fixture//'; do
    sed "$edit" valid.conf >"$config"
    reject 'Check repository encryption settings'
done
cp valid.conf "$config"
: >openbao.hcl
reject 'Missing or unreadable openbao.hcl'
printf 'fixture\n' >openbao.hcl
for pair in 'db_admin app/spring.datasource.password' \
    'db_admin grafana_admin' \
    'grafana_admin monitor_password' \
    'db_admin monitor_password' \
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
for file in grafana_admin app/eduops.bao.encryption-secret-id; do
    for invalid in '   ' 'REPLACE_hidden-fixture' $'hidden-fixture\nother'; do
        printf '%s\n' "$invalid" >"secrets/$file"
        reject 'Credential separation'
    done
    printf 'hidden-fixture-%s\r\n' "$file" >"secrets/$file"
done
bash preflight.sh >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
MOCK_COMPOSE_RESULT=1 reject 'Check Docker Compose'
FAULT=json reject 'Invalid resolved Compose'
FAULT=legacy reject 'Check DB variant'
FAULT=variant reject 'Check DB variant'
DB_VARIANT=bookworm reject 'Check DB_VARIANT'
FAULT=backup reject 'Resolved backup mount'
FAULT=config reject 'Check pgBackRest configuration mount'
FAULT=credentials reject 'migrate: Check database credential'
FAULT=rw reject 'runtime: Check database credential'
FAULT=role reject 'runtime: Check database role'
for invalid in 'fixture-v27' 'hidden-fixture, fixture-v27 ' 'REPLACE_hidden-fixture' "$(printf '%101s' '' | tr ' ' x)"; do
    TEST_VERSIONS="$invalid" reject 'Check approved tax versions'
done
TEST_VERSIONS='example-1, example-2' bash preflight.sh >result 2>&1
FAULT=review reject 'standard app'
FAULT=write reject 'runtime restrictions'
FAULT=database-port reject 'migrate: Check published ports'
FAULT=public-web reject 'runtime: Check published ports'
FAULT=db-local reject 'Check PostgreSQL initialization authentication'
FAULT=db-privileges reject 'Check database privilege restrictions'
FAULT=db-host reject 'Check PostgreSQL initialization authentication'
FAULT=db-password reject 'Check PostgreSQL initialization authentication'
FAULT=extra-port reject 'Check published ports'
FAULT=host reject 'Check published ports'
FAULT=bridge reject 'Check internal network isolation'
FAULT=extra-transit reject 'Check internal network isolation'
FAULT=missing-transit reject 'Check internal network isolation'
FAULT=public-transit reject 'Check internal network isolation'
FAULT=shared-bao reject 'Check internal network isolation'
FAULT=external reject 'Check internal network isolation'
FAULT=bao-http reject 'Check OpenBao TLS'
FAULT=bao-write reject 'Check OpenBao TLS'
mkdir monitoring
printf 'fixture\n' >monitoring/targets.json
printf 'fixture\n' >monitoring/alertmanager.yml
reject 'Missing or unreadable secrets/alert_webhook' --alerts
for url in 'http://example.invalid/hidden-fixture' 'https://hidden-fixture@example.invalid/' \
    'https://example.invalid:bad/hidden-fixture' 'https://example.invalid/REPLACE_hidden-fixture' \
    $'https://example.invalid/hidden-fixture\n' 'https://example.invalid:/hidden-fixture'; do
    printf '%s\n' "$url" >secrets/alert_webhook
    reject 'Check protected HTTPS webhook' --alerts
done
printf 'https://example.invalid:443/hidden-fixture\r\n' >secrets/alert_webhook
FAULT=alert-mount reject 'Check Alertmanager networks' --alerts
FAULT=alert-shared-network reject 'Check Alertmanager networks' --alerts
FAULT=alert-shared-secret reject 'Check Alertmanager networks' --alerts
FAULT=alert-duplicate reject 'Check Alertmanager networks' --alerts
for fault in alert-alias alert-config alert-bind alert-directory; do
    FAULT="$fault" reject 'Check Alertmanager networks' --alerts
done
FAULT=alert-unrelated bash preflight.sh --alerts >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
FAULT=alert-short-target bash preflight.sh --alerts >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
bash preflight.sh --alerts >result 2>&1 || { cat result; exit 1; }
if grep -q 'hidden-fixture' result; then exit 1; fi
printf 'export DB_PASSWORD = hidden-fixture\n' >>.env
reject 'Keep credentials out'
printf 'DB_VARIANT=noble\nBACKUP_DIR=/mounted\n' >.env
printf 'DB_PASSWORD=hidden-fixture\nBAO_IMAGE=REPLACE_APPROVED_TAG\n' >>.env
reject 'Keep credentials out'
grep -q 'Resolve deployment placeholders' result
printf 'DB_VARIANT=noble\nBACKUP_DIR=/tmp\n' >.env
reject 'Independent backup mount'
printf 'DB_VARIANT=noble\nBACKUP_DIR=/mounted\n' >.env
issue_test_certificate() {
    openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=bao "$@" \
        -keyout secrets/bao-tls/server.key -out secrets/bao-tls/server.crt 2>/dev/null
    cp secrets/bao-tls/server.crt secrets/bao-tls/ca.crt
}
issue_test_certificate
cp secrets/bao-tls/ca.crt secrets/app/bao-ca.crt
reject 'OpenBao certificate SAN'
issue_test_certificate -addext subjectAltName=DNS:bao-old
cp secrets/bao-tls/ca.crt secrets/app/bao-ca.crt
reject 'OpenBao certificate validation failed'
issue_test_certificate -addext subjectAltName=DNS:localhost,DNS:bao
reject 'OpenBao certificate validation failed with secrets/app/bao-ca.crt'
cp secrets/bao-tls/ca.crt secrets/app/bao-ca.crt
bash preflight.sh --alerts >result 2>&1 || { cat result; exit 1; }
echo 'OpenBao certificate rotation checks passed.'
openssl genrsa -out secrets/bao-tls/server.key 2048 2>/dev/null
reject 'certificate and server key'
echo 'Deployment prerequisite negative checks passed.'
