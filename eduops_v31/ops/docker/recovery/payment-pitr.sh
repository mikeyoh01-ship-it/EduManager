#!/usr/bin/env bash
# Disposable PostgreSQL 17 fixtures only. The repository is shared, PGDATA is not.
set -euo pipefail
umask 077
export PGUSER=postgres
case "${2:-first}" in
first) repo=/backup; target=eduops_payment_reversed ;;
second) repo=/next; target=eduops_payment_submitted ;;
*) exit 2 ;;
esac
config=$repo/drill.conf
case "$1" in
backup)
    install -d -o postgres -m 700 "$repo/pgbackrest"
    sed -e "s|/backup/pgbackrest|$repo/pgbackrest|" -e "s/REPLACE_IN_PROTECTED_FILE/$(openssl rand -hex 32)/" /template.conf >"$config"
    chown postgres:postgres "$config"
    if [[ $repo == /next ]]; then
        # Keep the original repository read-only and archive the promoted timeline separately.
        test "$(psql -XAt -d postgres -c 'SELECT pg_is_in_recovery()')" = f
        gosu postgres pg_ctl -m fast -w stop
        cat >>"$PGDATA/postgresql.conf" <<'CONF'
archive_mode = on
archive_command = 'pgbackrest --config=/next/drill.conf --stanza=eduops archive-push %p'
CONF
        gosu postgres pg_ctl -l /tmp/payment-pitr.log -o '-c listen_addresses=*' -w start
        test "$(psql -XAt -d postgres -c 'SHOW archive_mode')" = on
    fi
    gosu postgres pgbackrest --config="$config" --stanza=eduops stanza-create
    gosu postgres pgbackrest --config="$config" --stanza=eduops check
    gosu postgres pgbackrest --config="$config" --stanza=eduops --type=full --start-fast backup
    ;;
point)
    psql -Xq -d postgres -v ON_ERROR_STOP=1 -v target="$target" <<'SQL'
SELECT pg_create_restore_point(:'target');
CREATE TABLE public.after_payment_point AS SELECT 1 AS marker;
SELECT pg_switch_wal();
SQL
    test "$(psql -XAt -d postgres -c 'SELECT marker FROM public.after_payment_point')" = 1
    gosu postgres pgbackrest --config="$config" --stanza=eduops check
    ;;
restore)
    test ! -e "$PGDATA/PG_VERSION"
    chown postgres:postgres "$PGDATA"
    chmod 700 "$PGDATA"
    gosu postgres pgbackrest --config="$config" --stanza=eduops --type=name --target="$target" --target-action=promote restore
    gosu postgres pg_ctl -l /tmp/payment-pitr.log -o '-c archive_mode=off -c listen_addresses=*' -w start ||
        { tail -20 /tmp/payment-pitr.log; exit 1; }
    for i in {1..60}; do
        if [[ $(psql -XAt -d postgres -c 'SELECT pg_is_in_recovery()') == f ]]; then break; fi
        sleep 1
    done
    test "$(psql -XAt -d postgres -c "SELECT NOT pg_is_in_recovery() AND to_regclass('public.after_payment_point') IS NULL")" = t
    echo "Payment PITR promoted at $target. Post-target marker excluded."
    ;;
*) exit 2 ;;
esac
