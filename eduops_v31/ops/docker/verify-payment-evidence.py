"""Smoke-test the psql export with V28 review constraints and a synthetic ledger."""
from pathlib import Path
import runpy
import subprocess
import tempfile


OPS = Path(__file__).resolve().parents[1]
CHECK = runpy.run_path(str(OPS / "check-payment-evidence.py"))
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
INSERT INTO edu.instructor_payment VALUES
    (md5('one')::uuid,'PERSON_33','synthetic',100,2,1,1,NULL,0,101,98,90,10,NULL),
    (md5('two')::uuid,'EXEMPT','synthetic',0,0,0,0,NULL,0,100,100,100,NULL,0);
INSERT INTO edu.instructor_payment_tax_review
SELECT id,v,md5('actor')::uuid,'hidden','synthetic',tax_mode,100,v,1,NULL,0,101,100-v,now()
FROM edu.instructor_payment CROSS JOIN (VALUES (2),(1)) versions(v) WHERE id=md5('one')::uuid;
SELECT json_build_array(json_build_object('code','T01','payment',md5('one')::uuid),
                        json_build_object('code','T05','payment',md5('two')::uuid)) AS cases
\gset
"""


def main():
    # No host mounts, ports or persistent data. Only the two CSV outputs leave the container.
    script = """
    set -eu
    cd /tmp
    initdb -D /tmp/db -A trust --no-locale -E UTF8 >/dev/null
    pg_ctl -D /tmp/db -l /tmp/server.log -o "-k /tmp -c listen_addresses=" -w start >/dev/null
    psql -Xq -h /tmp -v ON_ERROR_STOP=1 -f -
    cat review.csv ledger.csv
    """
    command = ["docker", "run", "--rm", "--pull=never", "--network", "none", "-i",
               "--user", "postgres", "--entrypoint", "bash", "eduops-db-noble:review-1228", "-c", script]
    data = subprocess.check_output(command, input=(SETUP + EXPORT).encode(), timeout=90)
    lines = data.splitlines(keepends=True)
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / "result.csv"
        path.write_bytes(b"".join(lines[:2]))
        _, history = CHECK["read_table"](path, history=True)
        path.write_bytes(b"".join(lines[2:]))
        _, ledger = CHECK["read_table"](path)
    if (set(history) != {"T01"} or set(ledger) != {"T01", "T05"}
            or history["T01"]["incomeTax"] != 2 or history["T01"]["netExpected"] != 98
            or ledger["T01"]["otherAmount"] is not None or ledger["T05"]["otherAmount"] != 0
            or any(history["T01"][key] != ledger["T01"][key] for key in CHECK["HISTORY_HEADER"])):
        raise RuntimeError("Exported fields differ from synthetic evidence")
    duplicate = SETUP + "SELECT json_build_array(json_build_object('code','T01','payment',id), " \
        "json_build_object('code','T02','payment',id)) AS cases FROM edu.instructor_payment LIMIT 1\n\\gset\n"
    result = subprocess.run(command, input=(duplicate + EXPORT).encode(), capture_output=True, timeout=90)
    if result.returncode == 0 or b"Invalid or duplicate payment case mapping" not in result.stderr:
        raise RuntimeError("Repeated payment was not rejected")
    print("Latest review, missing history, blank/zero amounts and duplicate mapping verified.")


if __name__ == "__main__":
    main()
