"""Exercise the real snapshot command, psql and comparator in one disposable container."""
import json
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile


HERE = Path(__file__).resolve().parent
FIXTURE = runpy.run_path(str(HERE / "verify-payment-evidence.py"))
DOCKERFILE = """FROM python:3.12-bookworm AS python
FROM postgres:17-bookworm
COPY --from=python /usr/local /opt/python
ENV PYTHONHOME=/opt/python LD_LIBRARY_PATH=/opt/python/lib
COPY . /fixture/
USER postgres
WORKDIR /tmp
ENTRYPOINT ["/bin/bash", "/fixture/test.sh"]
"""
TEST = r"""
set -eu
export PGHOST=/tmp PGUSER=postgres PGDATABASE=postgres
initdb -D /tmp/db -A trust --no-locale -E UTF8 >/dev/null
pg_ctl -D /tmp/db -l /tmp/server.log -o "-k /tmp -c listen_addresses=" -w start >/dev/null
psql -Xq -v ON_ERROR_STOP=1 -v drift=false -f /fixture/setup.sql
mkdir /tmp/work /tmp/scratch
cd /tmp/work
export TMPDIR=/tmp/scratch
printf original-review > review.csv
printf original-ledger > ledger.csv

check_snapshot() {
    code=0
    /opt/python/bin/python3 -B /fixture/verify-payment-snapshot.py /fixture/expected.csv /fixture/cases.json >result.log 2>&1 || code=$?
    if [ "$code" != "$1" ] || ! grep -Fq "$2" result.log; then
        cat result.log >&2
        exit 1
    fi
    test "$(cat review.csv)" = original-review
    test "$(cat ledger.csv)" = original-ledger
    test -z "$(ls -A "$TMPDIR")"
    if [ "$code" = 2 ]; then
        ! grep -q 'Expected cases:' result.log || exit 1
    fi
    echo "Snapshot exit $code verified, original files unchanged and scratch directory empty."
}

check_snapshot 0 'Expected cases: 10, issues: 0.'
psql -Xq -v ON_ERROR_STOP=1 -f /fixture/drift.sql
check_snapshot 1 'Expected cases: 10, issues: 3.'
# Only the second COPY needs this column. Fail after review.csv has been written.
psql -Xq -v ON_ERROR_STOP=1 -c 'ALTER TABLE edu.instructor_payment RENAME base_fee TO hidden_fee'
check_snapshot 2 'Snapshot failed.'
psql -Xq -v ON_ERROR_STOP=1 -c 'ALTER TABLE edu.instructor_payment RENAME hidden_fee TO base_fee'
check_snapshot 1 'Expected cases: 10, issues: 3.'
"""


def main():
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp)
        for name in ("export-payment-evidence.sql", "verify-payment-snapshot.py", "check-payment-evidence.py"):
            shutil.copyfile(HERE.parent / name, folder / name)
        shutil.copyfile(FIXTURE["EXPECTED"], folder / "expected.csv")
        for name, data in {
            "Dockerfile": DOCKERFILE, "test.sh": TEST, "setup.sql": FIXTURE["SETUP"],
            "drift.sql": FIXTURE["DRIFT"], "cases.json": json.dumps(FIXTURE["fixture_cases"]()),
        }.items():
            (folder / name).write_bytes(data.encode())
        image = subprocess.check_output(
            ["docker", "build", "--network=none", "--pull=false", "-q", str(folder)],
            text=True, timeout=300).strip()
    subprocess.run(["docker", "run", "--rm", "--pull=never", "--network", "none", image],
                   check=True, timeout=240)


if __name__ == "__main__":
    main()
