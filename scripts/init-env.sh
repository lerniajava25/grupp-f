#!/bin/sh
# Creates (or completes) your local .env for KommunFix with random secrets, so that
# `docker compose up` works with no manual steps (garage-init imports the same S3 key the backend
# uses). Run from the repository root:  ./scripts/init-env.sh
#
# - Copies .env.example to .env if .env does not exist.
# - Fills only EMPTY secrets (and the placeholder POSTGRES_PASSWORD=change-me); values you have set
#   are never changed, so it is safe to run again.
# - Prints only variable names, never values. GOOGLE_API_KEY stays as it is: add your own.
# Usage: scripts/init-env.sh [ENV_FILE] [EXAMPLE_FILE]   (defaults: .env and .env.example)
set -eu

ENV_FILE="${1:-.env}"
EXAMPLE="${2:-.env.example}"

hex() { # hex <bytes>
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex "$1"
  else
    od -An -N"$1" -tx1 /dev/urandom | tr -d ' \n'
  fi
}

current() { # current <KEY> -> value in $ENV_FILE (empty if missing)
  grep "^$1=" "$ENV_FILE" | head -n 1 | cut -d= -f2- || true
}

set_value() { # set_value <KEY> <VALUE>: replaces the KEY= line, or appends it
  tmp="$ENV_FILE.tmp.$$"
  if grep -q "^$1=" "$ENV_FILE"; then
    awk -v key="$1" -v value="$2" 'index($0, key "=") == 1 { print key "=" value; next } { print }' \
      "$ENV_FILE" >"$tmp"
  else
    cat "$ENV_FILE" >"$tmp"
    printf '%s=%s\n' "$1" "$2" >>"$tmp"
  fi
  mv "$tmp" "$ENV_FILE"
}

fill() { # fill <KEY> <VALUE> [PLACEHOLDER]: sets KEY if it is empty (or still the placeholder)
  value="$(current "$1")"
  if [ -z "$value" ] || { [ $# -ge 3 ] && [ "$value" = "$3" ]; }; then
    set_value "$1" "$2"
    echo "init-env: generated $1"
  fi
}

if [ ! -f "$ENV_FILE" ]; then
  cp "$EXAMPLE" "$ENV_FILE"
  chmod 600 "$ENV_FILE"
  echo "init-env: created $ENV_FILE from $EXAMPLE"
fi

fill POSTGRES_PASSWORD "$(hex 16)" change-me
fill GARAGE_RPC_SECRET "$(hex 32)"
fill GARAGE_ADMIN_TOKEN "$(hex 32)"
fill S3_ACCESS_KEY_ID "GK$(hex 12)"
fill S3_SECRET_ACCESS_KEY "$(hex 32)"

if [ -z "$(current GOOGLE_API_KEY)" ]; then
  echo "init-env: GOOGLE_API_KEY is empty: the backend uses the fake AI analyzer."
  echo "init-env: for real suggestions, add your own free key (README: AI analysis with Gemini)."
fi
echo "init-env: $ENV_FILE is ready (never commit it)."
