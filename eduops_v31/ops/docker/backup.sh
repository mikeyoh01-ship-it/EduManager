#!/usr/bin/env bash
set -Eeuo pipefail

cd "$(dirname "$(readlink -f "$0")")"
test -f .env || { echo 'Missing ops/docker/.env.' >&2; exit 2; }
backup_dir="$(sed -n 's/^BACKUP_DIR=//p' .env | tail -n 1)"
[[ "$backup_dir" == /* && "$(realpath -e -- "$backup_dir")" != / ]] && mountpoint -q "$backup_dir" || {
  echo 'BACKUP_DIR must be a mounted independent backup device.' >&2
  exit 2
}
DB_VARIANT=$(sed -n 's/^DB_VARIANT=//p' .env)
[[ "$DB_VARIANT" == noble || "$DB_VARIANT" == bookworm ]] || { echo 'Invalid DB_VARIANT.' >&2; exit 2; }
export DB_VARIANT
repo="$backup_dir/pgbackrest-$DB_VARIANT"
[[ -d "$repo" && ! -L "$repo" ]] || { echo 'Prepare pgbackrest on the mounted backup device.' >&2; exit 2; }
export BACKUP_DIR="$backup_dir"
test -f secrets/pgbackrest.conf || { echo 'Missing protected pgbackrest.conf.' >&2; exit 2; }

backup_type="${1:-diff}"
case "$backup_type" in
  full|diff|incr) ;;
  *) echo 'Usage: ./backup.sh [full|diff|incr]' >&2; exit 2 ;;
esac

compose=(docker compose --env-file .env -f compose.yaml -f compose.backup.yaml)
db=("${compose[@]}" exec -T -u postgres db)
host_repo=$(stat -Lc '%d:%i' -- "$repo")
container_repo=$("${db[@]}" stat -Lc '%d:%i' /backup/pgbackrest)
[[ "$host_repo" == "$container_repo" ]] || {
  echo 'The running database is not using the mounted backup repository.' >&2
  exit 2
}
"${db[@]}" pgbackrest --stanza=eduops check
"${db[@]}" pgbackrest --stanza=eduops --type="$backup_type" backup
"${db[@]}" pgbackrest --stanza=eduops info
