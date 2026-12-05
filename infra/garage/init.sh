#!/bin/sh
# One-shot Garage setup for LOCAL DEVELOPMENT, run by the garage-init service in
# docker-compose.yml. Uses the Garage admin API v2 (no manual steps):
#   1. storage layout for the single node (first start only)
#   2. the image bucket S3_BUCKET (private: website access is never enabled)
#   3. the backend's access key S3_ACCESS_KEY_ID / S3_SECRET_ACCESS_KEY from .env (imported, so it
#      always matches the backend's config)
#   4. read/write/owner permission for that key on that bucket
# Safe to run on every start: each step checks what already exists. Never prints the secret key
# or the admin token.
set -eu

ADMIN="${GARAGE_ADMIN_URL:-http://garage:3903}"
AUTH="Authorization: Bearer ${GARAGE_ADMIN_TOKEN:?GARAGE_ADMIN_TOKEN is not set}"
BUCKET="${S3_BUCKET:?S3_BUCKET is not set}"
KEY_ID="${S3_ACCESS_KEY_ID:-}"
SECRET="${S3_SECRET_ACCESS_KEY:-}"
KEY_NAME="kommunfix-backend"
CAPACITY=1073741824 # 1 GiB, plenty for local test images
OUT="$(mktemp)"
trap 'rm -f "$OUT"' EXIT

fail() {
  echo "garage-init: $*" >&2
  exit 1
}

if ! echo "$KEY_ID" | grep -Eq '^GK[0-9a-f]{24}$'; then
  fail "S3_ACCESS_KEY_ID must be GK followed by 24 hex characters. Run ./scripts/init-env.sh or generate one: echo GK\$(openssl rand -hex 12)"
fi
if ! echo "$SECRET" | grep -Eq '^[0-9a-f]{64}$'; then
  fail "S3_SECRET_ACCESS_KEY must be 64 hex characters. Run ./scripts/init-env.sh or generate one: openssl rand -hex 32"
fi

# api METHOD PATH [JSON] -> HTTP status; response body in $OUT
api() {
  if [ $# -ge 3 ]; then
    curl -sS -o "$OUT" -w '%{http_code}' -X "$1" -H "$AUTH" -H 'Content-Type: application/json' \
      --data "$3" "$ADMIN$2"
  else
    curl -sS -o "$OUT" -w '%{http_code}' -X "$1" -H "$AUTH" "$ADMIN$2"
  fi
}

# First value of a JSON string field in $OUT (Garage answers with pretty-printed JSON).
field() {
  grep -o "\"$1\": *\"[^\"]*\"" "$OUT" | head -n 1 | sed 's/.*: *"\(.*\)"/\1/'
}

# First value of a JSON number field in $OUT.
number() {
  grep -o "\"$1\": *[0-9][0-9]*" "$OUT" | head -n 1 | sed 's/.*: *//'
}

expect() {
  status="$1"
  shift
  case "$status" in
    2??) ;;
    *) fail "$* failed (HTTP $status): $(tr -d '\n' <"$OUT" | cut -c1-300)" ;;
  esac
}

echo "garage-init: waiting for the Garage admin API at $ADMIN"
tries=0
until [ "$(api GET /v2/GetClusterStatus 2>/dev/null || true)" = "200" ]; do
  tries=$((tries + 1))
  [ "$tries" -lt 60 ] || fail "Garage admin API did not answer (is GARAGE_ADMIN_TOKEN the same for both services?)"
  sleep 1
done

if [ "$(number layoutVersion)" = "0" ]; then
  node="$(field id)"
  [ -n "$node" ] || fail "no node id in the cluster status"
  expect "$(api POST /v2/UpdateClusterLayout \
    "{\"roles\":[{\"id\":\"$node\",\"zone\":\"dc1\",\"capacity\":$CAPACITY,\"tags\":[]}]}")" \
    "assign layout"
  expect "$(api POST /v2/ApplyClusterLayout '{"version":1}')" "apply layout"
  echo "garage-init: storage layout applied"
else
  echo "garage-init: storage layout already set"
fi

status="$(api GET "/v2/GetBucketInfo?globalAlias=$BUCKET")"
if [ "$status" = "404" ]; then
  expect "$(api POST /v2/CreateBucket "{\"globalAlias\":\"$BUCKET\"}")" "create bucket $BUCKET"
  echo "garage-init: bucket $BUCKET created"
else
  expect "$status" "look up bucket $BUCKET"
  echo "garage-init: bucket $BUCKET already exists"
fi
bucket_id="$(field id)"
[ -n "$bucket_id" ] || fail "no id for bucket $BUCKET"

status="$(api GET "/v2/GetKeyInfo?id=$KEY_ID")"
if [ "$status" = "404" ] || [ "$status" = "400" ]; then
  expect "$(api POST /v2/ImportKey \
    "{\"accessKeyId\":\"$KEY_ID\",\"secretAccessKey\":\"$SECRET\",\"name\":\"$KEY_NAME\"}")" \
    "import access key $KEY_ID"
  echo "garage-init: access key $KEY_ID imported"
else
  expect "$status" "look up access key $KEY_ID"
  echo "garage-init: access key $KEY_ID already exists"
fi

expect "$(api POST /v2/AllowBucketKey \
  "{\"bucketId\":\"$bucket_id\",\"accessKeyId\":\"$KEY_ID\",\"permissions\":{\"read\":true,\"write\":true,\"owner\":true}}")" \
  "allow key $KEY_ID on bucket $BUCKET"
echo "garage-init: key $KEY_ID can read/write bucket $BUCKET. Done."
