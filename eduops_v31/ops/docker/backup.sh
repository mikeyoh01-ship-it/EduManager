#!/usr/bin/env bash
set -Eeuo pipefail

cd "$(dirname "$(readlink -f "$0")")"
test -f .env || { echo 'Missing ops/docker/.env.' >&2; exit 2; }
backup_dir="$(sed -n 's/^BACKUP_DIR=//p' .env | tail -n 1)"
test -n "$backup_dir" && mountpoint -q "$backup_dir" || {
  echo 'BACKUP_DIR must be a mounted independent backup device.' >&2
  exit 2
}
test -f secrets/pgbackrest.conf || { echo 'Missing protected pgbackrest.conf.' >&2; exit 2; }

backup_type="${1:-diff}"
case "$backup_type" in
  full|diff|incr) ;;
  *) echo 'Usage: ./backup.sh [full|diff|incr]' >&2; exit 2 ;;
esac

compose=(docker compose --env-file .env -f compose.yaml -f compose.backup.yaml)
"${compose[@]}" exec -u postgres db pgbackrest --stanza=eduops check
"${compose[@]}" exec -u postgres db pgbackrest --stanza=eduops --type="$backup_type" backup
"${compose[@]}" exec -u postgres db pgbackrest --stanza=eduops info
