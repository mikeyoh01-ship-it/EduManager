#!/usr/bin/env bash
# Exercise the Linux host backup wrapper with a tmpfs mount and a fake Compose client.
set -euo pipefail
work=$(mktemp -d)
cd "$work"
cp /backup.sh /check-repository.awk .
mkdir secrets /mounted/pgbackrest-noble
config=secrets/pgbackrest.conf
printf '[global]\nrepo1-cipher-type=aes-256-cbc\nrepo1-cipher-pass=hidden-fixture\n' >"$config"
export PATH="$work:$PATH"
cat >docker <<'SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
[[ "$*" == *"exec -T -u postgres db "* ]]
[[ "$BACKUP_DIR" == /mounted ]]
if [[ "$*" == *" stat "*pgbackrest.conf ]]; then
    stat -Lc '%d:%i' "${CONFIG_FILE:-secrets/pgbackrest.conf}"
elif [[ "$*" == *" stat "* ]]; then
    repo=${REPOSITORY:-/mounted/pgbackrest-noble}
    stat -Lc '%d:%i' "$repo"
    if [[ ${SWAP_REPO:-} == yes ]]; then
        mv "$repo" "$repo.old"
        mkdir "$repo"
    fi
else
    echo "$*" >>commands
    if [[ ${FAIL_AT:-} == "${!#}" ]]; then exit 1; fi
fi
SCRIPT
chmod +x docker
reject() {
    if bash backup.sh full >result 2>&1; then
        echo "Expected backup rejection at line ${BASH_LINENO[0]}" >&2
        exit 1
    fi
    if grep -q hidden-fixture result; then exit 1; fi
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
cp "$config" old.conf
CONFIG_FILE=old.conf reject
sed 's/aes-256-cbc/none/' old.conf >"$config"
reject
for invalid in REPLACE_IN_PROTECTED_FILE ''; do
    sed "s/hidden-fixture/$invalid/" old.conf >"$config"
    reject
done
cp old.conf "$config"
echo 'repo1-cipher-type=none' >>"$config"
reject
cp old.conf "$config"
for stage in check backup info; do
    if FAIL_AT="$stage" bash backup.sh full >result 2>&1; then exit 1; fi
    grep -q " $stage$" <(tail -1 commands)
    : >commands
done
BACKUP_DIR=/tmp bash backup.sh diff
test "$(wc -l <commands)" = 3
grep -q -- '--type=diff backup' commands
mv commands noble-commands
mkdir /mounted/pgbackrest-resolute-review /mounted/pgbackrest-bookworm
variants=(noble bookworm resolute-review)
for variant in "${variants[@]}"; do
    printf 'BACKUP_DIR=/mounted\nDB_VARIANT=%s\n' "$variant" >.env
    for mounted in "${variants[@]}"; do
        if [[ $mounted != "$variant" ]]; then
            REPOSITORY="/mounted/pgbackrest-$mounted" reject
            grep -q 'not using the mounted backup repository' result
        fi
    done
    repo="/mounted/pgbackrest-$variant"
    REPOSITORY="$repo" bash backup.sh full
    test "$(wc -l <commands)" = 3
    grep -q -- '--type=full backup' commands
    mv commands "$variant-full-commands"
    REPOSITORY="$repo" SWAP_REPO=yes reject
    grep -q 'not using the mounted backup repository' result
    rmdir "$repo"
    mv "$repo.old" "$repo"
done
echo 'Backup mount and repository checks passed.'
