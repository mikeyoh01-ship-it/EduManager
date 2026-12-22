#!/usr/bin/env bash
# Build only local CI tags. The raw image report stays on the disposable runner.
set -euo pipefail
cd "$(dirname "$0")/../.."
service=${1:?missing image selection}
tag="eduops-$service:ci-${GITHUB_SHA:?}"
options=()
case "$service" in
  app) file=backend ;;
  web|db-bookworm|db-noble|db-resolute-review) file=$service ;;
  bao) file=services; options+=(--go-tools --require-bao) ;;
  clamav)
    tag=clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd
    docker pull "$tag"
    ;;
  *) echo 'Unknown image selection' >&2; exit 2 ;;
esac
if [[ $service != clamav ]]; then
    docker build --pull -f "ops/docker/Dockerfile.$file" -t "$tag" .
fi
work=$(mktemp -d)
status=0
python3 ops/docker/scan-images.py --refresh-db "${options[@]}" \
    --cache-volume "eduops-trivy-${GITHUB_RUN_ID:?}-${GITHUB_RUN_ATTEMPT:?}-$service" \
    "$work/raw" "$tag" || status=$?
if [[ ! -s $work/raw/summary.json ]]; then
    echo "::error::Image inspection incomplete for $service" >&2
    exit 2
fi
python3 ops/docker/export-image-review.py --targets "$work/report" "$work/raw"
echo "report=$work/report" >>"${GITHUB_OUTPUT:?}"
python3 ops/github/check-security.py image "$work/report" "$tag" "$status"
