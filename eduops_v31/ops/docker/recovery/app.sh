#!/usr/bin/env bash
set -euo pipefail
test -s /drill/db-pass
export EDUOPS_TEST_DB_PASSWORD="$(cat /drill/db-pass)"
if [[ $1 == upload ]]; then
    mkdir -p /root/.m2
    cp -r /cache/. /root/.m2/
    cp -r /source/src /source/pom.xml .
    export EDUOPS_STORAGE_DIRECTORY=/drill/source/files
else
    export EDUOPS_STORAGE_DIRECTORY=/drill/restored/source/files
    export SPRING_FLYWAY_ENABLED=false
fi
mvn -o -B -ntp -Dtest="RecoveryLiveIT#$1" test
grep -q "name=.$1." target/surefire-reports/TEST-*RecoveryLiveIT.xml
if grep -q '<skipped' target/surefire-reports/TEST-*RecoveryLiveIT.xml; then exit 1; fi
