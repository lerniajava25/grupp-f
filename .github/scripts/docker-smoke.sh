#!/usr/bin/env bash
# Docker smoke test for the ci job: builds backend/Dockerfile, starts the app with
# `docker compose --profile app` (PostGIS, Garage, garage-init, backend) and fails unless
# /api/health answers {"status":"ok"} within SMOKE_TIMEOUT seconds. Never pushes an image.
# Always tears everything down (including its volumes), in its own compose project
# (kommunfix-smoke), so local development data is never touched. Run from the repository root.
# The "docker-smoke:" lines are parsed by .github/scripts/ci-report/ (keep them stable).
#
# Env: SMOKE_TIMEOUT (default 180 s, counted after the containers started), SMOKE_INTERVAL
# (default 3 s), BACKEND_PORT (default 8080). Needs a .env; one is created with random secrets by
# scripts/init-env.sh if missing.
set -uo pipefail

TIMEOUT="${SMOKE_TIMEOUT:-180}"
INTERVAL="${SMOKE_INTERVAL:-3}"
PORT="${BACKEND_PORT:-8080}"
URL="http://127.0.0.1:${PORT}/api/health"
# Its own compose project: `down -v` below never touches a developer's local KommunFix data.
export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-kommunfix-smoke}"

teardown() {
  docker compose --profile app down -v >/dev/null 2>&1 || true
}
trap teardown EXIT

backend_log() {
  docker compose --profile app logs --no-color --tail 60 backend 2>&1 \
    | while IFS= read -r line; do echo "docker-smoke: backend log: $line"; done
}

if [ ! -f .env ]; then
  sh scripts/init-env.sh .env .env.example >/dev/null
fi

echo "docker-smoke: building and starting the backend (docker compose --profile app up -d --build)"
if ! docker compose --profile app up -d --build; then
  echo "::error file=backend/Dockerfile::docker-smoke: FAILED: docker compose --profile app up failed (build or start)"
  backend_log
  exit 1
fi

SECONDS=0
while [ "$SECONDS" -lt "$TIMEOUT" ]; do
  body="$(curl -fsS --max-time 5 "$URL" 2>/dev/null || true)"
  if printf '%s' "$body" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"ok"'; then
    echo "docker-smoke: OK: /api/health answered ok after ${SECONDS} s"
    exit 0
  fi
  sleep "$INTERVAL"
done

echo "::error file=backend/Dockerfile::docker-smoke: FAILED: /api/health did not answer ok within ${TIMEOUT} s"
backend_log
exit 1
