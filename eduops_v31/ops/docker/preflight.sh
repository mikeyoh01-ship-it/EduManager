#!/usr/bin/env bash
# Read-only checks on the Linux Compose host. Never source .env or print its values.
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")"
failures=0
block() { printf 'BLOCK %s\n' "$1" >&2; failures=$((failures + 1)); }
present() { [[ -f "$1" && -s "$1" && -r "$1" ]]; }

modes=(runtime migrate)
if [[ $# == 1 && $1 == --alerts ]]; then
    modes+=(alerts)
    for file in monitoring/alertmanager.yml monitoring/targets.json secrets/alert_webhook; do
        if ! present "$file"; then block "Missing or unreadable $file"; fi
    done
    if ! python3 -IB check-compose-preflight.py webhook; then
        block 'Check protected HTTPS webhook file'
    fi
elif (( $# )); then
    block 'Usage: bash preflight.sh [--alerts]'
fi

for file in openbao.hcl application-container.yml prometheus.yml eduops.rules.yml; do
    if ! present "$file"; then block "Missing or unreadable $file"; fi
done

if ! present .env; then
    block 'Missing or unreadable ops/docker/.env'
else
    if grep -qE '^[[:space:]]*[^#[:space:]][^=]*=.*REPLACE_' .env; then
        block 'Resolve deployment placeholders in .env'
    fi
    if grep -qiE '^[[:space:]]*(export[[:space:]]+)?[[:alnum:]_]*(PASSWORD|SECRET|TOKEN|PASSPHRASE)[[:alnum:]_]*[[:space:]]*=' .env; then
        block 'Keep credentials out of .env'
    fi
    backup_dir=$(sed -n 's/^BACKUP_DIR=//p' .env | tail -n 1)
    variant=$(sed -n 's/^DB_VARIANT=//p' .env)
    if [[ "$variant" != noble && "$variant" != bookworm && "$variant" != resolute-review ]] ||
        [[ ${DB_VARIANT-$variant} != "$variant" ]]; then
        block 'Check DB_VARIANT in .env and shell'
        exit 1
    fi
    export DB_VARIANT="$variant"
    if [[ "$backup_dir" != /* || "$(realpath -e -- "$backup_dir" 2>/dev/null)" == / ]] ||
        ! mountpoint -q "$backup_dir" || [[ ! -d "$backup_dir/pgbackrest-$variant" || -L "$backup_dir/pgbackrest-$variant" ]]; then
        block 'Independent backup mount or pgbackrest directory unavailable'
    fi
    compose=(docker compose --env-file .env -f compose.yaml -f compose.backup.yaml)
    if ! command -v python3 >/dev/null || ! present check-compose-preflight.py; then
        block 'Install host Python 3 and check-compose-preflight.py for Compose validation'
    else
        for mode in "${modes[@]}"; do
            extra=()
            if [[ $mode == migrate ]]; then extra=(-f compose.migrate.yaml); fi
            if [[ $mode == alerts ]]; then extra=(-f compose.alerts.yaml); fi
            if ! "${compose[@]}" "${extra[@]}" config --format json 2>/dev/null |
                python3 -IB check-compose-preflight.py "$mode" "$backup_dir"; then
                block "Check Docker Compose and required variables for $mode"
            fi
        done
    fi
fi
for file in db_admin grafana_admin monitor_password pgbackrest.conf \
    app/spring.datasource.password migrate/spring.datasource.password \
    app/bao-ca.crt bao-tls/{server.crt,server.key,ca.crt} \
    app/eduops.bao.{encryption,decryption}-{role,secret}-id; do
    if ! present "secrets/$file"; then block "Missing or unreadable secrets/$file"; fi
done
if ! python3 -IB check-compose-preflight.py credentials; then
    block 'Credential separation or format failed. Check DB and Grafana passwords and OpenBao role and secret IDs'
fi
if present secrets/pgbackrest.conf; then
    if ! awk -f check-repository.awk secrets/pgbackrest.conf; then
        block 'Check repository encryption settings'
    fi
fi
if present secrets/bao-tls/server.crt && present secrets/bao-tls/server.key; then
    if ! openssl x509 -in secrets/bao-tls/server.crt -noout -ext subjectAltName 2>/dev/null |
        grep -Eiq '(^|[[:space:],])DNS:bao([[:space:],]|$)'; then
        block 'OpenBao certificate SAN must include DNS:bao'
    fi
    for ca in secrets/app/bao-ca.crt secrets/bao-tls/ca.crt; do
        if ! openssl verify -CAfile "$ca" -verify_hostname bao -purpose sslserver secrets/bao-tls/server.crt >/dev/null 2>&1; then
            block "OpenBao certificate validation failed with $ca"
        fi
    done
    if ! cert=$(openssl x509 -in secrets/bao-tls/server.crt -pubkey -noout 2>/dev/null) ||
        ! key=$(openssl pkey -in secrets/bao-tls/server.key -passin pass: -pubout 2>/dev/null) ||
        [[ "$cert" != "$key" ]]; then
        block 'OpenBao certificate and server key check failed'
    fi
fi
if (( failures )); then
    printf 'Deployment prerequisites not met (%d checks).\n' "$failures" >&2
    exit 1
fi
echo 'Local file, backup mount, TLS and Compose checks passed. Operator acceptance is still required.'
