#!/usr/bin/env bash
# Render examples only. Do not read a deployment .env or launch Compose services.
set -euo pipefail
cd "$(dirname "$0")/../docker"
export BACKUP_DIR=/mnt/eduops-backup MIGRATION_REVIEW_DIR=/srv/eduops-test-fixtures
base=(docker compose --env-file .env.example -f compose.yaml)
unset DB_VARIANT
"${base[@]}" config --quiet
base+=(-f compose.backup.yaml)
"${base[@]}" config --format json | python3 -IB check-compose-preflight.py runtime "$BACKUP_DIR"
for variant in bookworm resolute-review; do
    DB_VARIANT=$variant "${base[@]}" config --format json | DB_VARIANT=$variant python3 -IB check-compose-preflight.py runtime "$BACKUP_DIR"
    DB_VARIANT=$variant "${base[@]}" -f compose.migrate.yaml config --format json | DB_VARIANT=$variant python3 -IB check-compose-preflight.py migrate "$BACKUP_DIR"
done
"${base[@]}" -f compose.migrate.yaml config --format json | python3 -IB check-compose-preflight.py migrate "$BACKUP_DIR"
"${base[@]}" -f compose.alerts.yaml config --format json | python3 -IB check-compose-preflight.py alerts "$BACKUP_DIR"
"${base[@]}" -f compose.migration-review.yaml config --quiet
# Exercise the isolated DB variant matrix, including duplicate webhook rejection.
python3 -IB recovery/test-compose-templates.py
docker run --rm --network none --read-only --tmpfs /tmp \
    -v "$PWD/eduops.rules.yml:/etc/prometheus/eduops.rules.yml:ro" \
    -v "$PWD/monitoring/rules.test.yml:/test.yml:ro" \
    --entrypoint /bin/promtool prom/prometheus:v3.17.0 test rules /test.yml
isolated=(docker run --rm --network none --read-only --tmpfs /tmp:rw,exec,nosuid,nodev
    --tmpfs /mounted -v "$PWD/check-repository.awk:/check-repository.awk:ro")
"${isolated[@]}" \
    -v "$PWD/preflight.sh:/preflight.sh:ro" \
    -v "$PWD/check-compose-preflight.py:/check-compose-preflight.py:ro" \
    -v "$PWD/recovery/preflight-test.sh:/test.sh:ro" \
    python:3.12-bookworm bash /test.sh
"${isolated[@]}" \
    -v "$PWD/backup.sh:/backup.sh:ro" \
    -v "$PWD/recovery/guard.sh:/test.sh:ro" \
    python:3.12-bookworm bash /test.sh
