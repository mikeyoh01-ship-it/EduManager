#!/usr/bin/env bash
set -euo pipefail
export PGUSER=postgres PGDATABASE=eduops_book_import_test PGTZ=UTC PGCLIENTENCODING=UTF8
cd /transfer
version=${3:-51}
[[ $version == 51 || $version == 53 ]] || exit 2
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
    for ((v=1; v<=version; v++)); do sql -f /migrations/V${v}__*.sql; done
    bash /checks/tests/book-payments.sh
    sql <<'SQL'
INSERT INTO edu.organization(name) VALUES ('한빛교육'), ('가온교육'), ('나래교육'), ('서울연수원');
INSERT INTO edu.education_year VALUES (2026) ON CONFLICT DO NOTHING;
INSERT INTO edu.education_season(business_year,season_code,sort_order)
VALUES (2026,'UNCLASSIFIED',99) ON CONFLICT DO NOTHING;
WITH recipient AS (
    INSERT INTO edu.payee(type,legal_name) VALUES ('PERSON','V51-test') RETURNING id
), payment AS (
    INSERT INTO edu.instructor_payment(organization_id,payee_id,business_year,season_code,
        purpose,tax_mode,base_fee,material_fee,other_amount,reimbursed_amount,withholding_base,supply_amount,
        source_net,gross_amount,net_expected,actual_paid,income_tax,local_tax,status,paid_at,approved_by)
    SELECT o.id,r.id,2026,'UNCLASSIFIED','V51-test','PERSON_33',8500,1000,0,500,9500,NULL,
           9670.1250,10000,9670,9670,300,30,'PAID',
           '2026-01-10 09:00+09','10000000-0000-0000-0000-000000000001'
    FROM edu.organization o CROSS JOIN recipient r WHERE o.name='한빛교육'
    RETURNING id
)
INSERT INTO edu.tax_remittance(instructor_payment_id,tax_month,income_tax,local_tax)
SELECT id,'2026-01-01',300,30 FROM payment;
WITH batch AS (
    INSERT INTO edu.payment_batch(business_year,season_code,batch_no,status)
    VALUES (2026,'UNCLASSIFIED',1,'APPROVED') RETURNING id
)
UPDATE edu.instructor_payment SET batch_id=batch.id FROM batch WHERE purpose='V51-test';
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
sql -f /checks/reconcile-ledger.sql > "$1.ledger"
test "$(grep -c '^payment_allocation|' "$1.ledger")" = 2
test "$(grep -c '^payment_batch|' "$1.ledger")" = 1
sql -f /checks/reconcile-money.sql > "$1.money"
test -s "$1.money"
grep -Fxq 'instructor_payment|"PAID"|actual_paid|1|1|9670' "$1.money"
for field in 'base_fee|1|1|8500' 'material_fee|1|1|1000' 'other_amount|1|1|0' \
             'reimbursed_amount|1|1|500' 'withholding_base|1|1|9500' \
             'supply_amount|1|0|' 'source_net|1|1|9670.1250'; do
    grep -Fxq "instructor_payment|\"PAID\"|$field" "$1.money"
done
grep -Fxq 'tax_remittance|"PENDING"|income_tax|1|1|300' "$1.money"
echo "$1 financial groups: $(wc -l < "$1.money")"
sql > "$1.rows" <<'SQL'
SELECT format('SELECT %L, count(*), md5(string_agg(row_to_json(t)::text, chr(10) ORDER BY row_to_json(t)::text COLLATE "C")) FROM edu.%I t', tablename, tablename)
FROM pg_tables WHERE schemaname='edu' ORDER BY tablename COLLATE "C"
\gexec
SQL
test -s "$1.rows"
sql > "$1.sequences" <<'SQL'
SELECT format('SELECT %L,last_value,is_called FROM edu.%I', sequencename, sequencename)
FROM pg_sequences WHERE schemaname='edu' ORDER BY sequencename COLLATE "C"
\gexec
SQL
test -s "$1.sequences"
sql > "$1.access" <<'SQL'
SELECT c.relname, pg_get_userbyid(c.relowner), r.rolname, p.privilege,
       CASE WHEN c.relkind='S' THEN has_sequence_privilege(r.oid,c.oid,p.privilege)
            ELSE has_table_privilege(r.oid,c.oid,p.privilege) END
FROM pg_class c CROSS JOIN pg_roles r
CROSS JOIN LATERAL unnest(CASE WHEN c.relkind='S' THEN ARRAY['USAGE','SELECT','UPDATE']
    ELSE ARRAY['SELECT','INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER'] END) p(privilege)
WHERE c.relnamespace='edu'::regnamespace AND c.relkind IN ('r','p','v','m','S')
  AND r.rolname IN ('edu_owner','edu_migrate','edu_app')
ORDER BY c.relname COLLATE "C",r.rolname COLLATE "C",p.privilege COLLATE "C";
SQL
test -s "$1.access"
sql > "$1.columns" <<'SQL'
SELECT c.relname, a.attname, pg_get_userbyid(p.grantee), p.privilege_type, p.is_grantable
FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid
CROSS JOIN LATERAL aclexplode(a.attacl) p
WHERE c.relnamespace='edu'::regnamespace AND NOT a.attisdropped
ORDER BY c.relname COLLATE "C", a.attname COLLATE "C", 3, 4, 5;
SQL
if [[ $version == 53 ]]; then
    grep -Fxq 'course_run|settlement_status|edu_app|UPDATE|f' "$1.columns"
    for col in invoice_status instructor_payment_status report_status contract_status performance_certificate_status; do
        grep -Fxq "course_run|$col|edu_app|SELECT|f" "$1.columns"
    done
fi
echo "$1 explicit column grants: $(wc -l < "$1.columns")"
echo "$1 sequences: $(wc -l < "$1.sequences"), privilege checks: $(wc -l < "$1.access")"
echo "$1 tables: $(wc -l < "$1.rows")"
}
snapshot "$1"
if [[ $1 == source ]]; then
    # Offsetting allocations and a changed batch number leave financial sums unchanged.
    sql -c BEGIN -c "UPDATE edu.payment_allocation SET amount=CASE amount WHEN 75 THEN 76 WHEN 50 THEN 49 END" \
        -c "UPDATE edu.payment_batch SET batch_no=2" \
        -f /checks/reconcile-ledger.sql -c ROLLBACK > probe.ledger
    awk -F'|' 'NR==FNR { original[$2]=$3; next }
        !($2 in original) { exit 1 }
        original[$2]!=$3 { changed[$1]++; total++ }
        END { if (total!=3 || changed["payment_allocation"]!=2 || changed["payment_batch"]!=1) exit 1 }
    ' source.ledger probe.ledger
    sql -f /checks/reconcile-ledger.sql > restored.ledger
    diff -q source.ledger restored.ledger
    echo 'Offsetting allocations and changed batch detected; probe rolled back.'
fi
sql > "$1.results" <<'SQL'
SELECT string_agg(name, ',' ORDER BY name) FROM edu.organization WHERE name ILIKE '%교육%';
SELECT count(*) FROM edu.organization WHERE name LIKE '서울%';
SELECT sum(amount)=150 FROM edu.payment WHERE transfer_ref IS DISTINCT FROM 'V51-return';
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
    diff -q "$baseline.money" "$1.money"
    diff -q "$baseline.ledger" "$1.ledger"
    diff -u "$baseline.rows" "$1.rows"
    diff -u "$baseline.sequences" "$1.sequences"
    diff -u "$baseline.access" "$1.access"
    diff -u "$baseline.columns" "$1.columns"
    diff -u source.results "$1.results"
    [[ $(cut -d '|' -f 2 source.mixed) == "$(cut -d '|' -f 2 "$1.mixed")" ]]
    if [[ $(cut -d '|' -f 1 source.mixed) != "$(cut -d '|' -f 1 "$1.mixed")" ]]; then
        echo 'Mixed-name ordering differs. Review before switching DB images.' >&2
        exit 43
    fi
    echo "V$version logical restore, Korean ordering/search and payment checks passed."
    if [[ $1 == target && ${2:-} == True ]]; then
        sql -c "INSERT INTO edu.organization(name) VALUES ('V51-roundtrip')"
        sql -c "SELECT nextval('edu.course_code_seq')"
        sql -c "INSERT INTO edu.payment(amount,paid_at,transfer_ref) VALUES (1,now(),'V51-return')"
        snapshot return
        if diff -q target.money return.money; then
            echo 'Missing payment change in return snapshot.' >&2
            exit 1
        else
            [[ $? == 1 ]]
        fi
        pg_dump -Fc -f return.dump
    fi
fi
