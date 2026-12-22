#!/bin/sh
set -eu
umask 077
export BAO_ADDR=https://127.0.0.1:8200 BAO_CACERT=/drill/ca.crt
wait_state() {
    for i in $(seq 1 60); do
        if bao status -format=json 2>/dev/null | grep -Eq "$1"; then return; fi
        sleep 1
    done
    echo "OpenBao state timeout" >&2
    exit 1
}
wait_active() {
    for i in $(seq 1 60); do
        if test "$(bao read -field=is_self sys/leader 2>/dev/null)" = true; then return; fi
        sleep 1
    done
    echo "OpenBao leader election timeout" >&2
    exit 1
}
case "$1" in
serve)
    mkdir /tmp/raft
    sed -e 's|https://bao:|https://127.0.0.1:|g' -e 's|0.0.0.0:|127.0.0.1:|' \
        -e 's|/openbao/data|/tmp/raft|' -e 's|/openbao/tls/server.crt|/drill/ca.crt|' \
        -e 's|/openbao/tls/server.key|/drill/server.key|' /template.hcl >/tmp/bao.hcl
    exec bao server -config=/tmp/bao.hcl
    ;;
prepare|restore)
    wait_state '"initialized": *false'
    # Single-share setup for this disposable fixture only.
    bao operator init -key-shares=1 -key-threshold=1 >/tmp/initial
    awk '/^Unseal Key 1:/ {print $NF}' /tmp/initial >/tmp/unseal
    awk '/^Initial Root Token:/ {print $NF}' /tmp/initial >/tmp/token
    test -s /tmp/unseal && test -s /tmp/token
    bao operator unseal "$(cat /tmp/unseal)" >/dev/null
    export BAO_TOKEN=$(cat /tmp/token)
    wait_state '"sealed": *false'
    wait_active
    if test "$1" = restore; then
        bao operator raft snapshot restore -force /drill/restored/source/raft.snap
        wait_state '"sealed": *true'
        bao operator unseal "$(cat /drill/transit/unseal)" >/dev/null
        wait_state '"sealed": *false'
        unset BAO_TOKEN
        wait_active
        echo 'Raft snapshot restored and unsealed with original fixture key.'
        exit 0
    fi
    cp /tmp/unseal /drill/transit/unseal
    bao secrets enable transit
    bao auth enable approle
    keys='attachment-dek payee-rrn payee-account payee-holder'
    for key in $keys; do
        bao write "transit/keys/$key" type=aes256-gcm96 >/dev/null
    done
    for op in encrypt decrypt; do
        for key in $keys; do
            printf 'path "transit/%s/%s" { capabilities = ["update"] }\n' "$op" "$key"
        done | bao policy write "$op" -
        bao write auth/approle/role/$op token_policies=$op token_ttl=5m token_max_ttl=10m >/dev/null
        prefix=/drill/credentials/eduops.bao.${op}ion
        bao read -field=role_id auth/approle/role/$op/role-id >"$prefix-role-id"
        bao write -field=secret_id -f auth/approle/role/$op/secret-id >"$prefix-secret-id"
    done
    ;;
snapshot)
    export BAO_TOKEN=$(cat /tmp/token)
    bao operator raft snapshot save /drill/source/raft.snap
    test -s /drill/source/raft.snap
    ;;
*) exit 2 ;;
esac
