#!/usr/bin/env bash
set -euo pipefail
export PGUSER=postgres PGDATABASE=eduops_book_import_test PGTZ=UTC PGCLIENTENCODING=UTF8
cd /transfer
for i in {1..90}; do
    if pg_isready -q -h 127.0.0.1; then break; fi
    sleep 1
done
sql() { psql -XqAt -v ON_ERROR_STOP=1 "$@"; }
[[ $(sql -c 'SHOW server_encoding') == UTF8 ]]
sql -c 'SHOW server_version; SELECT datcollate, datctype FROM pg_database WHERE datname=current_database();'
sql -c 'CREATE ROLE edu_owner NOLOGIN; CREATE ROLE edu_migrate NOLOGIN; CREATE ROLE edu_app NOLOGIN;'
case "$1" in
source)
    for v in {1..51}; do sql -f /migrations/V${v}__*.sql; done
    bash /checks/tests/book-payments.sh
    sql <<'SQL'
INSERT INTO edu.organization(name) VALUES ('한빛교육'), ('가온교육'), ('나래교육'), ('서울연수원');
SQL
    pg_dump -Fc -f source.dump
    ;;
target)
    pg_restore --exit-on-error --single-transaction -d "$PGDATABASE" source.dump
    ;;
rollback)
    pg_restore --exit-on-error --single-transaction -d "$PGDATABASE" return.dump
    [[ $(sql -c "SELECT count(*) FROM edu.organization WHERE name='V51-roundtrip'") == 1 ]]
    ;;
*) exit 2 ;;
esac
snapshot() {
sql > "$1.rows" <<'SQL'
SELECT format('SELECT %L, count(*), md5(string_agg(row_to_json(t)::text, chr(10) ORDER BY row_to_json(t)::text COLLATE "C")) FROM edu.%I t', tablename, tablename)
FROM pg_tables WHERE schemaname='edu' ORDER BY tablename COLLATE "C"
\gexec
SQL
test -s "$1.rows"
echo "$1 tables: $(wc -l < "$1.rows")"
}
snapshot "$1"
sql > "$1.results" <<'SQL'
SELECT string_agg(name, ',' ORDER BY name) FROM edu.organization WHERE name ILIKE '%교육%';
SELECT count(*) FROM edu.organization WHERE name LIKE '서울%';
SELECT sum(amount)=150 FROM edu.payment;
SELECT sum(amount)=125 FROM edu.payment_allocation;
SELECT count(*) FROM edu.book_payment;
SQL
cat "$1.results"
[[ $(cat "$1.results") == $'가온교육,나래교육,한빛교육\n1\nt\nt\n2' ]]
# Identical locale labels on glibc and musl do not guarantee identical pagination.
sql > "$1.mixed" <<'SQL'
WITH sample(name) AS (VALUES ('가온교육'), ('가온-교육'), ('가온A'), ('가온b'), ('a교육'), ('B교육'), ('서울연수원'))
SELECT string_agg(name, ',' ORDER BY name),
       string_agg(name, ',' ORDER BY name COLLATE "en-US-x-icu")
FROM sample;
SQL
cat "$1.mixed"
if [[ $1 != source ]]; then
    baseline=source
    if [[ $1 == rollback ]]; then baseline=return; fi
    diff -u "$baseline.rows" "$1.rows"
    diff -u source.results "$1.results"
    [[ $(cut -d '|' -f 2 source.mixed) == "$(cut -d '|' -f 2 "$1.mixed")" ]]
    echo 'V51 logical restore, Korean ordering/search and payment checks passed.'
    if [[ $(cut -d '|' -f 1 source.mixed) != "$(cut -d '|' -f 1 "$1.mixed")" ]]; then
        echo 'Mixed-name ordering differs. Review before switching DB images.' >&2
        exit 43
    fi
    if [[ $1 == target && ${2:-} == True ]]; then
        sql -c "INSERT INTO edu.organization(name) VALUES ('V51-roundtrip')"
        snapshot return
        pg_dump -Fc -f return.dump
    fi
fi
