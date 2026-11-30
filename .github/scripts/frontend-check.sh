#!/usr/bin/env bash
# Verifies that the frontend has every npm script CI requires (lint, test, build).
# The "frontend-check:" messages are parsed by .github/scripts/ci-report/ (keep them stable).
set -uo pipefail

pkg=frontend/package.json
if [ ! -f "$pkg" ]; then
  echo "::error file=$pkg::frontend-check: missing frontend/package.json"
  exit 1
fi

status=0
for script in lint test build; do
  if ! node -e 'const p = require(require("path").resolve(process.argv[1])); process.exit(p.scripts && p.scripts[process.argv[2]] ? 0 : 1)' "$pkg" "$script"; then
    echo "::error file=$pkg::frontend-check: missing npm script \"$script\" in frontend/package.json"
    status=1
  fi
done

if [ "$status" -eq 0 ]; then
  echo "frontend-check: OK (lint, test, build)"
fi
exit "$status"
