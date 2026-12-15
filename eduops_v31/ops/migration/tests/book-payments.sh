#!/usr/bin/env bash
set -euo pipefail

if [[ "$(psql -XAtc 'SELECT current_database()')" != eduops_book_import_test ]]; then
  echo 'Run only against a disposable eduops_book_import_test database with V19 applied.' >&2
  exit 2
fi

fixture=$(mktemp -d)
trap 'rm -f -- "$fixture/valid.csv" "$fixture/mixed.csv" "$fixture/check.csv"; rmdir -- "$fixture"' EXIT
tool=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)/book-payments.sh
approver=10000000-0000-0000-0000-000000000001
organization=20000000-0000-0000-0000-000000000001
payment=50000000-0000-0000-0000-000000000001
other_payment=50000000-0000-0000-0000-000000000002
batch=60000000-0000-0000-0000-000000000001
source_hash=$(printf 'synthetic source\n' | sha256sum | cut -d ' ' -f 1)

psql -X -v ON_ERROR_STOP=1 <<'SQL'
INSERT INTO edu.employee_user (id, login_id, display_name, password_hash, active)
VALUES ('10000000-0000-0000-0000-000000000001', 'synthetic.import', 'Synthetic reviewer', 'fixture-only', true);
INSERT INTO edu.user_role (user_id, role_code)
VALUES ('10000000-0000-0000-0000-000000000001', 'SUPER_ADMIN');
INSERT INTO edu.organization (id, name)
VALUES ('20000000-0000-0000-0000-000000000001', 'Synthetic institution'),
    ('20000000-0000-0000-0000-000000000002', 'Second synthetic institution');
INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING;
INSERT INTO edu.book_order (id, organization_id, business_year, status, shipping_fee)
VALUES ('30000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 2026, 'CONFIRMED', 20);
INSERT INTO edu.book_order_item (order_id, title_snapshot, quantity, unit_price)
VALUES ('30000000-0000-0000-0000-000000000001', 'Synthetic book', 2, 100);
INSERT INTO edu.payable (id, book_order_id, amount)
VALUES ('40000000-0000-0000-0000-000000000001', '30000000-0000-0000-0000-000000000001', 220);
INSERT INTO edu.payment (id, amount, paid_at)
VALUES ('50000000-0000-0000-0000-000000000001', 100, TIMESTAMPTZ '2026-01-10 09:00+09'),
    ('50000000-0000-0000-0000-000000000002', 50, TIMESTAMPTZ '2026-01-11 09:00+09');
INSERT INTO edu.payment_allocation (payment_id, payable_id, amount)
VALUES ('50000000-0000-0000-0000-000000000001', '40000000-0000-0000-0000-000000000001', 75),
    ('50000000-0000-0000-0000-000000000002', '40000000-0000-0000-0000-000000000001', 50);
SQL

header=payment_id,organization_id,source_locator,source_amount
printf '%s\n%s,%s,1:2,100\n' "$header" "$payment" "$organization" > "$fixture/valid.csv"
cp -- "$fixture/valid.csv" "$fixture/mixed.csv"
printf '%s,20000000-0000-0000-0000-000000000002,1:3,50\n' "$other_payment" >> "$fixture/mixed.csv"

mapping_hash() { sha256sum < "$1" | cut -d ' ' -f 1; }
field() { awk -F, -v hash="$1" -v column="$2" '$1 == hash { print $column }'; }
link_count() { psql -XAtc 'SELECT count(*) FROM edu.book_payment'; }

check="$fixture/check.csv"
reject_batch() {
  local hash preview ledger result
  hash=$(mapping_hash "$check")
  preview=$(bash "$tool" preview "$check" "$batch" "$source_hash" "$approver" "$1" "$2")
  ledger=$(field "$hash" 4 <<< "$preview")
  grep -Fq "$3" <<< "$preview"
  if result=$(bash "$tool" apply "$check" "$batch" "$source_hash" "$approver" "$1" "$2" "$hash" "$ledger" 2>&1); then
    echo 'Invalid source mapping accepted.' >&2; exit 1
  fi
  grep -Fq "$3" <<< "$result"
  [[ "$(link_count)" == 0 ]]
  [[ "$(psql -XAtc 'SELECT count(*) FROM edu.book_payment_import_batch')" == 0 ]]
}

# Two wrong amounts cancel out in the batch total.
printf '%s\n%s,%s,1:2,50\n%s,%s,1:3,100\n' "$header" "$payment" "$organization" "$other_payment" "$organization" > "$check"
reject_batch 2 150 '1:2,SOURCE_AMOUNT_MISMATCH'
grep -Fq '1:3,SOURCE_AMOUNT_MISMATCH' <<< "$(bash "$tool" preview "$check" "$batch" "$source_hash" "$approver" 2 150)"
printf '%s\n%s,%s,1:2,101\n' "$header" "$payment" "$organization" > "$check"
reject_batch 1 100 'SOURCE_TOTAL_MISMATCH'
cut -d, -f1-3 "$fixture/valid.csv" > "$check"
reject_batch 1 100 'SOURCE_AMOUNT_REQUIRED'
for amount in '' 0 -1 100.1 1e2 1000000000000000000; do
  printf '%s\n%s,%s,1:2,%s\n' "$header" "$payment" "$organization" "$amount" > "$check"
  if invalid=$(bash "$tool" preview "$check" "$batch" "$source_hash" "$approver" 1 100 2>&1); then
    echo 'Invalid source amount accepted.' >&2; exit 1
  fi
  grep -q 'positive whole won' <<< "$invalid"
done

mixed_hash=$(mapping_hash "$fixture/mixed.csv")
mixed=$(bash "$tool" preview "$fixture/mixed.csv" "$batch" "$source_hash" "$approver" 2 150)
grep -q 'ORDER_OR_ORGANIZATION_INELIGIBLE' <<< "$mixed"
mixed_ledger=$(field "$mixed_hash" 4 <<< "$mixed")
if rejected=$(bash "$tool" apply "$fixture/mixed.csv" "$batch" "$source_hash" "$approver" 2 150 "$mixed_hash" "$mixed_ledger" 2>&1); then
  echo 'An invalid member must reject the entire batch.' >&2
  exit 1
fi
grep -q 'ORDER_OR_ORGANIZATION_INELIGIBLE' <<< "$rejected"
[[ "$(link_count)" == 0 ]]

valid_hash=$(mapping_hash "$fixture/valid.csv")
valid=$(bash "$tool" preview "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 100)
valid_ledger=$(field "$valid_hash" 4 <<< "$valid")
[[ "$(field "$valid_hash" 6 <<< "$valid")" == 0 && "$(link_count)" == 0 ]]
[[ "$(field "$valid_hash" 8 <<< "$valid")" == 100 ]]

if rejected=$(bash "$tool" apply "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 101 "$valid_hash" "$valid_ledger" 2>&1); then
  echo 'The approved amount must match the ledger.' >&2
  exit 1
fi
grep -q 'EXPECTED_TOTAL_MISMATCH' <<< "$rejected"
[[ "$(link_count)" == 0 ]]
psql -X -v ON_ERROR_STOP=1 -c "UPDATE edu.payment_allocation SET amount = 76 WHERE payment_id = '$payment'"
if rejected=$(bash "$tool" apply "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 100 "$valid_hash" "$valid_ledger" 2>&1); then
  echo 'The approved ledger fingerprint must detect changed allocation rows.' >&2
  exit 1
fi
grep -q 'APPROVED_LEDGER_CHANGED' <<< "$rejected"
[[ "$(psql -XAtc 'SELECT count(*) FROM edu.book_payment_import_batch')" == 0 ]]
[[ "$(link_count)" == 0 ]]
psql -X -v ON_ERROR_STOP=1 -c "UPDATE edu.payment_allocation SET amount = 75 WHERE payment_id = '$payment'"

# Simulate a missing history row after the preview and ensure no partial write survives.
psql -X -v ON_ERROR_STOP=1 <<'SQL'
CREATE FUNCTION edu.skip_test_import_item() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RETURN NULL; END;
$$;
CREATE TRIGGER skip_test_import_item BEFORE INSERT ON edu.book_payment_import_item
FOR EACH ROW EXECUTE FUNCTION edu.skip_test_import_item();
SQL
if rejected=$(bash "$tool" apply "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 100 "$valid_hash" "$valid_ledger" 2>&1); then
  echo 'Missing import item must cause rollback.' >&2; exit 1
fi
grep -q 'Post-import reconciliation failed' <<< "$rejected"
[[ "$(link_count)" == 0 && "$(psql -XAtc 'SELECT count(*) FROM edu.book_payment_import_batch')" == 0 ]]
psql -X -v ON_ERROR_STOP=1 -c 'DROP TRIGGER skip_test_import_item ON edu.book_payment_import_item; DROP FUNCTION edu.skip_test_import_item();'

bash "$tool" apply "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 100 "$valid_hash" "$valid_ledger"
replay=$(bash "$tool" apply "$fixture/valid.csv" "$batch" "$source_hash" "$approver" 1 100 "$valid_hash" "$valid_ledger")
[[ "$(field "$valid_hash" 7 <<< "$replay")" == t && "$(link_count)" == 1 ]]
[[ "$(psql -XAtc 'SELECT count(*) FROM edu.book_payment_import_item')" == 1 ]]
[[ "$(psql -XAtc 'SELECT sum(amount) FROM edu.payment')" == 150 ]]
[[ "$(psql -XAtc 'SELECT sum(amount) FROM edu.payment_allocation')" == 125 ]]

# Seed a pre-upgrade batch with its original three-column hash.
old_batch=60000000-0000-0000-0000-000000000002
printf 'payment_id,organization_id,source_locator\n%s,%s,1:3\n' "$other_payment" "$organization" > "$check"
old_hash=$(mapping_hash "$check")
old_preview=$(bash "$tool" preview "$check" "$old_batch" "$source_hash" "$approver" 1 50)
old_ledger=$(field "$old_hash" 4 <<< "$old_preview")
psql -X -v ON_ERROR_STOP=1 <<SQL
INSERT INTO edu.book_payment (payment_id, organization_id) VALUES ('$other_payment', '$organization');
INSERT INTO edu.book_payment_import_batch
    (id, source_sha256, mapping_sha256, ledger_sha256, approved_by, payment_count, payment_total)
VALUES ('$old_batch', '$source_hash', '$old_hash', '$old_ledger', '$approver', 1, 50);
INSERT INTO edu.book_payment_import_item (batch_id, source_sha256, source_locator, payment_id, organization_id)
VALUES ('$old_batch', '$source_hash', '1:3', '$other_payment', '$organization');
SQL
replay=$(bash "$tool" apply "$check" "$old_batch" "$source_hash" "$approver" 1 50 "$old_hash" "$old_ledger")
[[ "$(field "$old_hash" 7 <<< "$replay")" == t && "$(link_count)" == 2 ]]
echo 'Book payment import smoke test passed.'
