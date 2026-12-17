#!/usr/bin/env bash
# Exercise the Linux host backup wrapper with a tmpfs mount and a fake Compose client.
set -euo pipefail
work=$(mktemp -d)
cd "$work"
cp /backup.sh .
mkdir secrets /mounted/pgbackrest-noble
touch secrets/pgbackrest.conf
export PATH="$work:$PATH"
cat >docker <<'SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
[[ "$*" == *"exec -T -u postgres db "* ]]
[[ "$BACKUP_DIR" == /mounted ]]
if [[ "$*" == *" stat "* ]]; then
    stat -Lc '%d:%i' "${REPOSITORY:-/mounted/pgbackrest-noble}"
else
    echo "$*" >>commands
fi
SCRIPT
chmod +x docker
reject() {
    if bash backup.sh full 2>/dev/null; then exit 1; fi
    test ! -e commands
}
printf 'BACKUP_DIR=/\n' >.env
reject
printf 'BACKUP_DIR=/tmp\n' >.env
reject
printf 'BACKUP_DIR=/mounted\n' >.env
reject
printf 'DB_VARIANT=noble\n' >>.env
REPOSITORY=/tmp reject
BACKUP_DIR=/tmp bash backup.sh diff
test "$(wc -l <commands)" = 3
grep -q -- '--type=diff backup' commands
echo 'Backup mount and repository checks passed.'
