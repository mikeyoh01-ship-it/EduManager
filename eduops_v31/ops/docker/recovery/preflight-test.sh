#!/usr/bin/env bash
# Run only inside a disposable test container with a tmpfs at /mounted.
set -euo pipefail
work=$(mktemp -d)
cd "$work"
cp /preflight.sh .
export PATH="$work:$PATH"
printf '#!/bin/sh\nexit ${MOCK_COMPOSE_RESULT:-0}\n' >docker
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
    printf hidden-fixture >"secrets/$f"
done
printf 'repo1-cipher-type=aes-256-cbc\nrepo1-cipher-pass=hidden-fixture\n' >secrets/pgbackrest.conf
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=bao -addext subjectAltName=DNS:bao \
    -keyout secrets/bao-tls/server.key -out secrets/bao-tls/server.crt 2>/dev/null
cp secrets/bao-tls/server.crt secrets/bao-tls/ca.crt
cp secrets/bao-tls/server.crt secrets/app/bao-ca.crt
bash preflight.sh
MOCK_COMPOSE_RESULT=1 reject 'Check Docker Compose'
printf 'DB_PASSWORD=hidden-fixture\nBAO_IMAGE=REPLACE_APPROVED_TAG\n' >>.env
reject 'Keep credentials out'
grep -q 'Resolve deployment placeholders' result
printf 'BACKUP_DIR=/tmp\n' >.env
reject 'Independent backup mount'
printf 'BACKUP_DIR=/mounted\n' >.env
openssl genrsa -out secrets/bao-tls/server.key 2048 2>/dev/null
reject 'certificate and server key'
echo 'Deployment prerequisite negative checks passed.'
