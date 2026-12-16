#!/usr/bin/env bash
# Retry only Maven Central rate limiting. Never retry the security verdict.
set -euo pipefail
case ${1:-package} in
    package) goals=(-f backend/pom.xml -DskipTests clean package) ;;
    verify) goals=(clean verify '-Dtest=*Test,MigrationBridgeIT') ;;
    *) exit 2 ;;
esac
log=$(mktemp)
trap 'rm -f -- "$log"' EXIT
for delay in 30 90 0; do
    if mvn -B -ntp -U "${goals[@]}" 2>&1 | tee "$log"; then
        exit 0
    else
        result=${PIPESTATUS[0]}
    fi
    if (( result == 0 )); then exit 1; fi
    # A parent resolution failure is before any integration test can modify the test database.
    if [[ ${1:-package} == verify ]] && ! grep -q 'Non-resolvable parent POM.*repo\.maven\.apache\.org' "$log"; then
        exit "$result"
    fi
    if (( delay == 0 )) || ! grep -Ei 'repo\.maven\.apache\.org.*(HTTP Status:|status code:) 429' "$log" >/dev/null; then
        exit "$result"
    fi
    echo "Maven Central rate limit. Retrying in $delay seconds."
    sleep "$delay"
done
