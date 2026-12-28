"""Smoke-test the psql export with V28 review constraints and a synthetic ledger."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import runpy
import sys
import subprocess
import tempfile


OPS = Path(__file__).resolve().parents[1]
EXPECTED = Path(__file__).with_name("payment-evidence-synthetic.csv")
EXPORT = (OPS / "export-payment-evidence.sql").read_text(encoding="utf8")
MIGRATION = (OPS.parent / "backend/src/main/resources/db/migration/V28__instructor_payment_review_links.sql")
DDL = MIGRATION.read_text(encoding="utf8")
SETUP = """
CREATE SCHEMA edu;
CREATE TABLE edu.employee_user (id uuid PRIMARY KEY);
INSERT INTO edu.employee_user VALUES (md5('actor')::uuid);
CREATE TABLE edu.instructor_payment (
    id uuid PRIMARY KEY, tax_mode text, tax_rule_version text, withholding_base numeric(18,0),
    income_tax numeric(18,0), local_tax numeric(18,0), reimbursed_amount numeric(18,0),
    supply_amount numeric(18,0), vat_amount numeric(18,0), gross_amount numeric(18,0),
    net_expected numeric(18,0), base_fee numeric(18,0), material_fee numeric(18,0), other_amount numeric(18,0)
);
""" + DDL[DDL.index("CREATE TABLE edu.instructor_payment_tax_review"):DDL.index("GRANT SELECT")] + r"""
CREATE TEMP TABLE samples AS SELECT * FROM (VALUES
    ('T01','PERSON_33',100,2,1,1,NULL,0,90,10,NULL),
    ('T02','PERSON_88',100,7,2,0,NULL,0,90,10,0),
    ('T03','VAT_EXTRA',0,0,0,3,90,10,80,10,0),
    ('T04','VAT_INCLUDED',0,0,0,3,90,10,90,10,0),
    ('T05','EXEMPT',0,0,0,0,NULL,0,100,NULL,0),
    ('T06-before','PERSON_33',99,1,1,0,NULL,0,99,0,0),
    ('T06-at','PERSON_33',100,2,1,0,NULL,0,100,0,0),
    ('T06-after','PERSON_33',101,2,1,0,NULL,0,101,0,0),
    ('T06-included','PERSON_33',110,3,1,10,NULL,0,100,0,0),
    ('T06-excluded','PERSON_33',100,2,1,10,NULL,0,100,0,0)
) s(code,mode,base,income,local_tax,expenses,supply,vat,fee,material,other);
INSERT INTO edu.instructor_payment
SELECT md5(code)::uuid,mode,'synthetic',base,income,local_tax,expenses,supply,vat,
       gross,gross-income-local_tax,fee,material,other
FROM samples CROSS JOIN LATERAL (
    SELECT fee+coalesce(material,0)+coalesce(other,0)+expenses+
           CASE WHEN mode='VAT_EXTRA' THEN vat ELSE 0 END AS gross
) totals;
INSERT INTO edu.instructor_payment_tax_review
SELECT id,2,md5('actor')::uuid,'hidden',tax_rule_version,tax_mode,withholding_base,
       income_tax,local_tax,supply_amount,vat_amount,gross_amount,net_expected,now()
FROM edu.instructor_payment WHERE NOT :drift OR id<>md5('T05')::uuid;
INSERT INTO edu.instructor_payment_tax_review VALUES
    (md5('T01')::uuid,1,md5('actor')::uuid,'hidden','synthetic','PERSON_33',100,1,1,NULL,0,101,99,now());
"""
DRIFT = """
UPDATE edu.instructor_payment SET other_amount=0 WHERE id=md5('T01')::uuid;
INSERT INTO edu.instructor_payment_tax_review
SELECT payment_id,3,reviewer_id,evidence_ref,tax_rule_version,tax_mode,withholding_base,
       income_tax+1,local_tax,supply_amount,vat_amount,gross_amount,net_expected-1,now()
FROM edu.instructor_payment_tax_review WHERE payment_id=md5('T02')::uuid;
"""


def fixture_cases():
    # Match the deterministic synthetic payment IDs created by the SQL fixture.
    with EXPECTED.open(encoding="utf-8-sig", newline="") as stream:
        codes = [row["case"] for row in csv.DictReader(stream)]
    return [{"code": code, "payment": hashlib.md5(code.encode(), usedforsecurity=False).hexdigest()}
            for code in codes]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-image", default="eduops-db-noble:review-1228",
                        choices=("eduops-db-noble:review-1228", "postgres:17-bookworm"))
    args = parser.parse_args()
    cases = fixture_cases()
    with tempfile.TemporaryDirectory() as folder:
        mapping = Path(folder) / "cases.json"
        mapping.write_text(json.dumps(cases), encoding="utf-8")
        statement = runpy.run_path(str(OPS / "verify-payment-snapshot.py"))["export_input"](mapping)
    # No host mounts, ports or persistent data. Only the two CSV outputs leave the container.
    script = r"""
    set -eu
    cd /tmp
    initdb -D /tmp/db -A trust --no-locale -E UTF8 >/dev/null
    pg_ctl -D /tmp/db -l /tmp/server.log -o "-k /tmp -c listen_addresses=" -w start >/dev/null
    psql -Xq -h /tmp -v ON_ERROR_STOP=1 -v drift="${1:-false}" -f -
    cat review.csv
    printf '\0'
    cat ledger.csv
    """
    command = ["docker", "run", "--rm", "--pull=never", "--network", "none", "-i",
               "--user", "postgres", "--entrypoint", "bash", args.db_image, "-c", script]
    for changes, issues in [("", []), (DRIFT, [
        "T01: ledger differs in otherAmount", "T02: review differs in incomeTax",
        "T02: review differs in netExpected", "T05: missing review"])]:
        data = subprocess.check_output([*command, "fixture", "true" if changes else "false"],
                                       input=(SETUP + changes).encode() + statement, timeout=90)
        with tempfile.TemporaryDirectory() as folder:
            review, ledger = Path(folder) / "review.csv", Path(folder) / "ledger.csv"
            history, payments = data.split(b"\0")
            review.write_bytes(history)
            ledger.write_bytes(payments)
            result = subprocess.run([sys.executable, "-B", OPS / "check-payment-evidence.py",
                                     "--review-history", EXPECTED, review, ledger],
                                    capture_output=True, text=True, timeout=30)
            summary = f"Expected cases: 10, issues: {len(issues)}. Policy approval not verified."
            if result.returncode != int(bool(issues)) or result.stdout.splitlines()[1:] != issues + [summary]:
                raise RuntimeError(f"Unexpected evidence comparison: {result.stdout} {result.stderr}")
            print(summary)
    duplicate = SETUP + "SELECT json_build_array(json_build_object('code','T01','payment',id), " \
        "json_build_object('code','T02','payment',id)) AS cases FROM edu.instructor_payment LIMIT 1\n\\gset\n"
    result = subprocess.run(command, input=(duplicate + EXPORT).encode(), capture_output=True, timeout=90)
    if result.returncode == 0 or b"Invalid or duplicate payment case mapping" not in result.stderr:
        raise RuntimeError("Repeated payment was not rejected")
    print("Latest review, missing history, blank/zero amounts and duplicate mapping verified.")


if __name__ == "__main__":
    main()
