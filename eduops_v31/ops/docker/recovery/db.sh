#!/usr/bin/env bash
# Only invoked in the private recovery drill containers.
set -euo pipefail
umask 077
export PGDATA=/var/lib/postgresql/data PGUSER=postgres
if [[ $1 == prepare ]]; then
    mkdir -p /drill/{pgrepo,credentials,source,transit}
    chown postgres:postgres /drill/pgrepo
    openssl rand -hex 32 >/drill/db-pass
    chown postgres:postgres /drill/db-pass
    openssl rand -hex 32 >/drill/restic-pass
    openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost \
        -addext 'subjectAltName=IP:127.0.0.1,DNS:localhost' \
        -keyout /drill/server.key -out /drill/ca.crt 2>/dev/null
    sed "s/REPLACE_IN_PROTECTED_FILE/$(openssl rand -hex 32)/" /template.conf >/drill/pg.conf
    chown postgres:postgres /drill/pg.conf
fi
if [[ $1 == prepare || $1 == restore || $1 == restore-again ]]; then
    mkdir -p /etc/pgbackrest /backup
    chmod 755 /etc/pgbackrest /backup
    ln -s /drill/pgrepo /backup/pgbackrest
    install -o postgres -m 600 /drill/pg.conf /etc/pgbackrest/pgbackrest.conf
    chown postgres:postgres "$PGDATA"
    chmod 700 "$PGDATA"
    exec gosu postgres bash "$0" "pg-$1"
fi

verify_auth() {
    test "$(psql -XAt -c "SELECT count(*) FROM pg_hba_file_rules WHERE error IS NOT NULL OR auth_method IS DISTINCT FROM CASE WHEN type='local' THEN 'peer' ELSE 'scram-sha-256' END")" = 0
    test "$(PGPASSWORD=$(cat /drill/db-pass) psql -XAtw -h 127.0.0.1 -c 'SELECT 1')" = 1
    if PGPASSWORD=invalid-fixture psql -XAtw -h 127.0.0.1 -c 'SELECT 1' >/tmp/auth-check 2>&1; then exit 1; fi
    grep -q 'password authentication failed' /tmp/auth-check
    echo 'Peer and SCRAM checks passed.'
}

case "$1" in
pg-prepare)
    initdb --no-locale --encoding=UTF8 --auth-local=peer --auth-host=scram-sha-256 --pwfile=/drill/db-pass >/dev/null
    cat >>"$PGDATA/postgresql.conf" <<'CONF'
listen_addresses = '127.0.0.1'
archive_mode = on
archive_command = 'pgbackrest --stanza=eduops archive-push %p'
CONF
    pg_ctl -l /tmp/postgres.log -w start
    verify_auth
    psql -Xq -v ON_ERROR_STOP=1 -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
    createdb eduops_test
    pgbackrest --stanza=eduops stanza-create
    pgbackrest --stanza=eduops check
    ;;
backup)
    gosu postgres pgbackrest --stanza=eduops --type=full --start-fast backup
    ;;
point)
    exec gosu postgres bash "$0" pg-point
    ;;
pg-point)
    psql -Xq -v ON_ERROR_STOP=1 -d eduops_test <<'SQL'
INSERT INTO edu.payment (amount,paid_at) VALUES (900, now());
SELECT pg_create_restore_point('eduops_consistent');
INSERT INTO edu.payment (amount,paid_at) VALUES (77, now());
SELECT pg_switch_wal();
SQL
    test "$(psql -XAt -d eduops_test -c 'SELECT sum(amount) FROM edu.payment')" = 977
    pgbackrest --stanza=eduops check
    pgbackrest --stanza=eduops info
    ;;
resume)
    exec gosu postgres bash "$0" pg-resume
    ;;
pg-resume)
    # The original DB has been stopped. Resume archiving only inside this drill.
    pg_ctl -m fast -w stop
    pg_ctl -l /tmp/postgres.log -w start
    test "$(psql -XAt -c 'SHOW archive_mode')" = on
    pgbackrest --stanza=eduops check
    pgbackrest --stanza=eduops --type=full --start-fast backup
    psql -Xq -v ON_ERROR_STOP=1 -d eduops_test <<'SQL'
INSERT INTO edu.payment (amount,paid_at) VALUES (125, now());
SELECT pg_create_restore_point('eduops_after_recovery');
INSERT INTO edu.payment (amount,paid_at) VALUES (33, now());
SELECT pg_switch_wal();
SQL
    test "$(psql -XAt -d eduops_test -c 'SELECT count(*),sum(amount) FROM edu.payment')" = '3|1058'
    pgbackrest --stanza=eduops check
    ;;
pg-restore|pg-restore-again)
    target=eduops_consistent
    expected=900
    if [[ $1 == pg-restore-again ]]; then
        target=eduops_after_recovery
        expected=125,900
    fi
    pgbackrest --stanza=eduops --type=name --target="$target" --target-action=promote restore
    pg_ctl -l /tmp/postgres.log -o '-c archive_mode=off' -w start || { tail -20 /tmp/postgres.log; exit 1; }
    for i in {1..60}; do
        if [[ $(psql -XAt -c 'SELECT pg_is_in_recovery()') == f ]]; then break; fi
        sleep 1
    done
    test "$(psql -XAt -c 'SELECT pg_is_in_recovery()')" = f
    verify_auth
    test "$(psql -XAt -d eduops_test -c "SELECT string_agg(amount::text, ',' ORDER BY amount) FROM edu.payment")" = "$expected"
    test "$(psql -XAt -d eduops_test -c 'SELECT count(*) FROM edu.attachment')" = 1
    # Exercise a real write after promotion without advancing a business sequence.
    psql -Xq -v ON_ERROR_STOP=1 -d eduops_test <<'SQL'
BEGIN;
CREATE TABLE public.drill_write_probe (id integer PRIMARY KEY);
INSERT INTO public.drill_write_probe VALUES (1);
ROLLBACK;
SQL
    test "$(psql -XAt -d eduops_test -c "SELECT to_regclass('public.drill_write_probe') IS NULL")" = t
    echo "Verified $target. Later payment excluded."
    ;;
*) exit 2 ;;
esac
