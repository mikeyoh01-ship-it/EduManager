#!/usr/bin/env bash
set -Eeuo pipefail

cd "$(dirname "$(readlink -f "$0")")"
test -f .env || { echo 'Missing ops/docker/.env; prepare the protected deployment environment first.' >&2; exit 2; }
test -f secrets/migrate/spring.datasource.password || { echo 'Missing migration datasource password secret.' >&2; exit 2; }

# The one-shot application context runs Flyway and exits through migrate-only mode.
docker compose --env-file .env -f compose.yaml -f compose.migrate.yaml \
  run --rm --no-deps \
  -e SPRING_FLYWAY_ENABLED=true \
  app --eduops.cli.migrate-only=true \
  --eduops.bao.enabled=false \
  --eduops.payee.secure.enabled=false \
  --management.endpoint.health.group.readiness.include=readinessState,db,clamav
