#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 7 || $# -gt 9 ]]; then
  echo 'Usage: bash book-payments.sh preview|apply MAPPING.csv BATCH_UUID SOURCE_SHA256 APPROVER_UUID COUNT TOTAL_WON [APPROVED_MAPPING_SHA256 APPROVED_LEDGER_SHA256]' >&2
  exit 2
fi

mode=$1
mapping=$2
batch=$3
source_hash=$4
approver=$5
count=$6
total=$7
approved_hash=${8:-}
approved_ledger_hash=${9:-}
case "$mode" in
  preview) apply=false ;;
  apply)
    if [[ $# -ne 9 || ! "$approved_ledger_hash" =~ ^[0-9a-f]{64}$ ]]; then
      echo 'Apply requires the approved mapping and ledger SHA-256 hashes.' >&2; exit 2
    fi
    apply=true ;;
  *) echo 'Mode must be preview or apply.' >&2; exit 2 ;;
esac

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
umask 077
snapshot_dir=$(mktemp -d)
trap 'rm -f -- "$snapshot_dir/mapping.csv"; rmdir -- "$snapshot_dir"' EXIT
cp -- "$mapping" "$snapshot_dir/mapping.csv"
read -r mapping_hash _ < <(sha256sum < "$snapshot_dir/mapping.csv")

uuid='[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}'
header='payment_id,organization_id,source_locator'
if LC_ALL=C grep -qEv "^($header|$uuid,$uuid,[1-9][0-9]{0,4}:[1-9][0-9]{0,8})$" "$snapshot_dir/mapping.csv"; then
  echo 'Mapping file must contain the three canonical columns and UUID/row values only.' >&2
  exit 2
fi

if [[ "$apply" == true && "$mapping_hash" != "$approved_hash" ]]; then
  echo 'Mapping SHA-256 differs from the approved hash.' >&2
  exit 2
fi

psql -X --csv --no-password -v ON_ERROR_STOP=1 -v apply="$apply" -v batch_id="$batch" \
  -v source_sha256="$source_hash" -v mapping_sha256="$mapping_hash" -v approver="$approver" \
  -v approved_ledger_sha256="$approved_ledger_hash" -v expected_count="$count" -v expected_total="$total" \
  -f "$script_dir/book-payments.sql" < "$snapshot_dir/mapping.csv"
