#!/usr/bin/env bash
# Validates docker-compose.yml with `docker compose config -q`.
# Uses .env.example plus obvious placeholders for the required secrets (never real values).
# The "compose-check:" messages are parsed by .github/scripts/ci-report/ (keep them stable).
set -uo pipefail

export POSTGRES_PASSWORD="${POSTGRES_PASSWORD:-ci-placeholder-not-a-secret}"
export GARAGE_RPC_SECRET="${GARAGE_RPC_SECRET:-0000000000000000000000000000000000000000000000000000000000000000}"
export GARAGE_ADMIN_TOKEN="${GARAGE_ADMIN_TOKEN:-ci-placeholder-not-a-secret}"

if output=$(docker compose -f docker-compose.yml --env-file .env.example config -q 2>&1); then
  echo "compose-check: OK"
  exit 0
fi

while IFS= read -r line; do
  [ -n "$line" ] && echo "::error file=docker-compose.yml::compose-check: $line"
done <<< "$output"
exit 1
