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
row="$uuid,$uuid,[1-9][0-9]{0,4}:[1-9][0-9]{0,8}"
case "$(head -n 1 "$snapshot_dir/mapping.csv")" in
  "$header,source_amount") amounts=true; row="$row,[1-9][0-9]{0,17}" ;;
  "$header") amounts=false ;; # Historical batches retain their original file hash.
  *) echo 'Invalid mapping header.' >&2; exit 2 ;;
esac
lines=$(awk 'END {print NR}' "$snapshot_dir/mapping.csv")
if (( lines < 2 || lines > 10001 )) ||
   ! matched=$(LC_ALL=C grep -aExc "$row" "$snapshot_dir/mapping.csv") ||
   (( matched != lines - 1 )); then
  echo 'Expected 1-10000 rows of UUIDs, sheet:row and positive whole won (up to 18 digits).' >&2
  exit 2
fi

if [[ "$apply" == true && "$mapping_hash" != "$approved_hash" ]]; then
  echo 'Mapping SHA-256 differs from the approved hash.' >&2
  exit 2
fi

psql -X --csv --no-password -v ON_ERROR_STOP=1 -v apply="$apply" -v amounts="$amounts" -v batch_id="$batch" \
  -v source_sha256="$source_hash" -v mapping_sha256="$mapping_hash" -v approver="$approver" \
  -v approved_ledger_sha256="$approved_ledger_hash" -v expected_count="$count" -v expected_total="$total" \
  -f "$script_dir/book-payments.sql" < "$snapshot_dir/mapping.csv"
