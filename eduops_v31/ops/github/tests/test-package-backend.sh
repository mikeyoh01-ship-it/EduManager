#!/usr/bin/env bash
# Stub the network and clock for the rate-limit retry cases.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -f -- "$work"/{success,recover,limited,other,parent,tests}; rmdir "$work"' EXIT
for mode in success recover limited other parent tests; do
    (
        attempts=0
        sleep() {
            case "$attempts:$1" in
                0:30|1:90) attempts=$((attempts+1)) ;;
                *) exit 99 ;;
            esac
        }
        mvn() {
            echo attempt
            if [[ $mode == parent || $mode == tests ]]; then
                [[ "$*" == '-B -ntp -U clean verify -Dtest=*Test,MigrationBridgeIT' ]] || return 88
                if [[ $mode == tests ]]; then
                    echo 'Test failed: https://repo.maven.apache.org/maven2 HTTP Status: 429'
                    return 7
                fi
                if (( attempts == 1 )); then return 0; fi
                echo 'Non-resolvable parent POM for example: from/to central (https://repo.maven.apache.org/maven2): HTTP Status: 429'
                return 7
            fi
            if [[ $mode == success || ( $mode == recover && $attempts == 1 ) ]]; then return 0; fi
            if [[ $mode != other ]]; then echo 'https://repo.maven.apache.org/maven2 HTTP Status: 429'; fi
            return 7
        }
        if [[ $mode == parent || $mode == tests ]]; then
            source ./package-backend.sh verify
        else
            source ./package-backend.sh package
        fi
    ) >"$work/$mode" || return_code=$?
    count=$(grep -cx attempt "$work/$mode")
    case "$mode:$count:${return_code:-0}" in
        success:1:0|recover:2:0|limited:3:7|other:1:7|parent:2:0|tests:1:7) ;;
        *) exit 1 ;;
    esac
    unset return_code
done
