#!/usr/bin/env bash
# Bound Maven Central retries. Never retry the security verdict.
set -euo pipefail
runner=mvn
case ${1:-package} in
    image) runner=./mvnw; goals=(-DskipTests clean package) ;;
    package) goals=(-f backend/pom.xml -DskipTests clean package) ;;
    verify) goals=(clean verify '-Dtest=*Test,MigrationBridgeIT') ;;
    *) exit 2 ;;
esac
log=$(mktemp)
trap 'rm -f -- "$log"' EXIT
for delay in 30 90 0; do
    if "$runner" -B -ntp -U "${goals[@]}" 2>&1 | tee "$log"; then
        exit 0
    else
        result=${PIPESTATUS[0]}
    fi
    if (( result == 0 )); then exit 1; fi
    # A parent resolution failure is before any integration test can modify the test database.
    if [[ ${1:-package} == verify ]] && ! grep -q 'Non-resolvable parent POM.*repo\.maven\.apache\.org' "$log"; then
        exit "$result"
    fi
    if (( delay == 0 )); then exit "$result"; fi
    if [[ ${1:-package} == image ]] && grep -Eq 'Failed to fetch https://repo\.maven\.apache\.org/maven2/org/apache/maven/apache-maven/' "$log"; then
        reason="wrapper download failed"
    elif grep -Eq 'Non-resolvable parent POM.*Could not find artifact org\.springframework\.boot:spring-boot-starter-parent:pom:[^ ]+ in central \(https://repo\.maven\.apache\.org/maven2\)' "$log"; then
        reason="Spring Boot parent unavailable"
    elif grep -Eiq 'repo\.maven\.apache\.org.*(HTTP Status:|status code:) 429' "$log"; then
        reason="rate limit"
    else
        exit "$result"
    fi
    echo "Maven Central $reason. Retrying in $delay seconds."
    sleep "$delay"
done
