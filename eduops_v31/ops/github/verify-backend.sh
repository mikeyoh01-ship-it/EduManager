#!/usr/bin/env bash
# CI only. Use a synthetic signature and expose clamd only on runner loopback.
set -euo pipefail
cd "$(dirname "$0")/../../backend"
[[ ${EDUOPS_TEST_DB_URL:-} =~ ^jdbc:postgresql://127\.0\.0\.1:[0-9]+/eduops_test\?currentSchema=edu$ ]] || exit 2
marker=$(printf %s EDUOPS_CLAMAV_FIXTURE_SIGNATURE_V1 | od -An -tx1 | tr -d ' \n')
scanner=$(docker run --rm -d -p 127.0.0.1::3310 --entrypoint sh -e "MARKER_HEX=$marker" \
    clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd -ec '
    mkdir /tmp/fixture
    echo "EduOps.Test:0:*:$MARKER_HEX" >/tmp/fixture/eduops.ndb
    printf "%s\n" "TCPSocket 3310" "TCPAddr 0.0.0.0" "DatabaseDirectory /tmp/fixture" "Foreground yes" >/tmp/clamd.conf
    exec clamd --config-file=/tmp/clamd.conf')
trap 'docker stop -t 3 "$scanner" >/dev/null || true' EXIT
export EDUOPS_TEST_CLAMAV_HOST=127.0.0.1
endpoint=$(docker port "$scanner" 3310/tcp)
[[ $endpoint =~ ^127\.0\.0\.1:[0-9]+$ ]]
export EDUOPS_TEST_CLAMAV_PORT=${endpoint##*:}
python3 -IB - <<'PY'
import os, socket, time
port = int(os.environ["EDUOPS_TEST_CLAMAV_PORT"])
for _ in range(60):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=1) as client:
            client.sendall(b"nPING\n")
            if client.makefile("rb").readline().strip() == b"PONG":
                break
    except OSError:
        pass
    time.sleep(1)
else:
    raise SystemExit("ClamAV fixture not ready")
PY
# Use the hosted runner's Maven installation instead of downloading a second distribution.
mvn --version
mvn -B -ntp clean verify '-Dtest=*Test,MigrationBridgeIT'
python3 -IB - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
cases = [case for path in Path("target/surefire-reports").glob("TEST-*.xml")
         for case in ET.parse(path).iter("testcase")]
required = {
    ("AuthAndRbacIntegrationTest", "excelImportRequiresCleanVerdictsFromLiveClamAv"),
    ("MigrationBridgeIT", "recordsRealDecisionsAndComparesWithOfflineExport"),
}
# Surefire may append the injected JUnit parameter signature to the method name.
found = {(c.get("classname", "").split(".")[-1], c.get("name", "").partition("(")[0]) for c in cases}
if any(c.find("skipped") is not None for c in cases):
    raise SystemExit("Skipped backend tests")
if required - found:
    raise SystemExit(f"Missing integration tests: {sorted(required - found)}")
print(f"Verified {len(cases)} tests including ClamAV and the migration bridge.")
PY
