#!/usr/bin/env bash
# Retry only Maven Central rate limiting. Never retry the security verdict.
set -euo pipefail
log=$(mktemp)
trap 'rm -f -- "$log"' EXIT
for delay in 30 90 0; do
    if mvn -B -ntp -U -f backend/pom.xml -DskipTests clean package 2>&1 | tee "$log"; then
        exit 0
    else
        result=${PIPESTATUS[0]}
    fi
    if (( result == 0 )); then exit 1; fi
    if (( delay == 0 )) || ! grep -Ei 'repo\.maven\.apache\.org.*(HTTP Status:|status code:) 429' "$log" >/dev/null; then
        exit "$result"
    fi
    echo "Maven Central rate limit. Retrying in $delay seconds."
    sleep "$delay"
done
