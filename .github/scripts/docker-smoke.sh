#!/usr/bin/env bash
# Docker smoke test for the ci job: builds backend/Dockerfile, starts the app with
# `docker compose --profile app` (PostGIS, Garage, garage-init, backend) and fails unless
# /api/health answers {"status":"ok"} within SMOKE_TIMEOUT seconds. Never pushes an image.
# With --frontend (always used in CI) it then builds and starts frontend/Dockerfile and fails unless
# Nginx serves index.html on / and on a client-side route, and proxies /api/health to the backend,
# and unless the configuration Nginx runs with (`nginx -T` in the container) passes the incoming
# X-Forwarded-Proto on (its own scheme only when the header is missing) and X-Forwarded-Host too.
# Behind the tunnel Nginx gets plain HTTP, so its own scheme would make every request http for the
# backend. No endpoint under /api shows the scheme the backend sees, so the configuration is checked.
# The backend is started and checked first: a backend that crashes is reported as such, instead of
# `up` waiting for it to become healthy before starting the frontend.
# Always tears everything down (including its volumes), in its own compose project
# (kommunfix-smoke), so local development data is never touched. Run from the repository root.
# The "docker-smoke:" lines are parsed by .github/scripts/ci-report/ (keep them stable).
#
# Env: SMOKE_TIMEOUT (default 180 s, counted after the containers started), SMOKE_INTERVAL
# (default 3 s), BACKEND_PORT (default 8080), FRONTEND_PORT (default 8081). Needs a .env; one is created with random secrets by
# scripts/init-env.sh if missing.
set -uo pipefail

FRONTEND=false
for arg in "$@"; do
  case "$arg" in
    --frontend) FRONTEND=true ;;
    *) echo "docker-smoke: unknown option: $arg" >&2; exit 2 ;;
  esac
done

TIMEOUT="${SMOKE_TIMEOUT:-180}"
INTERVAL="${SMOKE_INTERVAL:-3}"
PORT="${BACKEND_PORT:-8080}"
URL="http://127.0.0.1:${PORT}/api/health"
FRONTEND_URL="http://127.0.0.1:${FRONTEND_PORT:-8081}"
# Its own compose project: `down -v` below never touches a developer's local KommunFix data.
export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-kommunfix-smoke}"

teardown() {
  docker compose --profile app down -v >/dev/null 2>&1 || true
}
trap teardown EXIT

service_log() {
  docker compose --profile app logs --no-color --tail 60 "$1" 2>&1 \
    | while IFS= read -r line; do echo "docker-smoke: $1 log: $line"; done
}

# answers <url> <extended regex>: polls until the body matches, at most TIMEOUT seconds.
answers() {
  local body
  SECONDS=0
  while [ "$SECONDS" -lt "$TIMEOUT" ]; do
    body="$(curl -fsS --max-time 5 "$1" 2>/dev/null || true)"
    if printf '%s' "$body" | grep -Eq "$2"; then
      return 0
    fi
    sleep "$INTERVAL"
  done
  return 1
}

# fail <service> <message>
fail() {
  echo "::error file=$1/Dockerfile::docker-smoke: FAILED: $2"
  service_log "$1"
  exit 1
}

HEALTH_OK='"status"[[:space:]]*:[[:space:]]*"ok"'
INDEX_HTML='<div id="root">'

if [ ! -f .env ]; then
  sh scripts/init-env.sh .env .env.example >/dev/null
fi

echo "docker-smoke: building and starting the backend (docker compose --profile app up -d --build)"
docker compose --profile app up -d --build backend \
  || fail backend "docker compose --profile app up failed (build or start)"
answers "$URL" "$HEALTH_OK" || fail backend "/api/health did not answer ok within ${TIMEOUT} s"
echo "docker-smoke: OK: /api/health answered ok after ${SECONDS} s"

if [ "$FRONTEND" = true ]; then
  echo "docker-smoke: building and starting the frontend"
  docker compose --profile app up -d --build frontend \
    || fail frontend "frontend: docker compose --profile app up failed (build or start)"
  answers "$FRONTEND_URL/" "$INDEX_HTML" \
    || fail frontend "frontend / did not serve index.html within ${TIMEOUT} s"
  answers "$FRONTEND_URL/smoke/client-side-route" "$INDEX_HTML" \
    || fail frontend "frontend client-side route did not serve index.html within ${TIMEOUT} s"
  answers "$FRONTEND_URL/api/health" "$HEALTH_OK" \
    || fail frontend "frontend /api/health did not answer ok through Nginx within ${TIMEOUT} s"
  echo "docker-smoke: OK: frontend serves index.html and proxies /api/health"

  nginx_conf="$(docker compose --profile app exec -T frontend nginx -T 2>/dev/null || true)"
  forwarded_ok=true
  for pattern in \
    'map[[:space:]]+\$http_x_forwarded_proto[[:space:]]+\$forwarded_proto[[:space:]]*\{' \
    '^[[:space:]]*default[[:space:]]+\$http_x_forwarded_proto;' \
    '^[[:space:]]*""[[:space:]]+\$scheme;' \
    'proxy_set_header[[:space:]]+X-Forwarded-Proto[[:space:]]+\$forwarded_proto;' \
    'proxy_set_header[[:space:]]+X-Forwarded-Host[[:space:]]+\$http_x_forwarded_host;'; do
    printf '%s\n' "$nginx_conf" | grep -Eq "$pattern" || forwarded_ok=false
  done
  if printf '%s\n' "$nginx_conf" | grep -Eq 'X-Forwarded-Proto[[:space:]]+\$scheme;'; then
    forwarded_ok=false
  fi
  [ "$forwarded_ok" = true ] \
    || fail frontend "frontend: Nginx does not pass X-Forwarded-Proto (with \$scheme only as fallback) and X-Forwarded-Host on to the backend (nginx -T)"
  echo "docker-smoke: OK: Nginx passes X-Forwarded-Proto (or its own scheme) and X-Forwarded-Host on"
fi
