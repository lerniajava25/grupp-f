#!/usr/bin/env bash
# Fails if a PR modifies, deletes or renames an existing Flyway migration (AGENTS.md "Database").
# Applied migrations are immutable: Flyway's checksum validation breaks every database that already
# ran them. A fix always goes in a NEW migration. There is deliberately no override label.
#
# Usage: migration-guard.sh <base-sha> <head-sha>   (run by .github/workflows/migration-guard.yml)
# SECURITY: only runs git diff on the PR's commits; never checks out or executes PR code.
# The output lines are parsed by .github/scripts/ci-report/ (keep them stable).
set -euo pipefail

base="${1:?usage: migration-guard.sh <base-sha> <head-sha>}"
head="${2:?usage: migration-guard.sh <base-sha> <head-sha>}"
dir="backend/src/main/resources/db/migration/"

merge_base=$(git merge-base "$base" "$head")

# M=modified, D=deleted, T=type change, R=renamed/moved. Added (A) and copied (C) files are new
# migrations and always allowed. --no-renames would hide a rename as delete+add; we report it as one.
changed=$(git diff --name-status --find-renames "$merge_base" "$head" \
  | awk -F'\t' -v dir="$dir" '
      index($2, dir) != 1 { next }
      $1 ~ /^M/ { print $2 " (modified)" }
      $1 ~ /^T/ { print $2 " (modified)" }
      $1 ~ /^D/ { print $2 " (deleted)" }
      $1 ~ /^R/ { print $2 " (renamed to " $3 ")" }
    ')

if [ -z "$changed" ]; then
  echo "migration-guard: OK (no existing migration was modified, deleted or renamed)"
  exit 0
fi

echo "Existing migrations modified, deleted or renamed in this PR:"
echo "$changed" | sed 's/^/  - /'
echo "::error::migration-guard: applied Flyway migrations must never change. Restore them and put the fix in a new migration (AGENTS.md)."
exit 1
