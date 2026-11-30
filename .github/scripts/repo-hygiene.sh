#!/usr/bin/env bash
# Repository layout checks, run by the `ci` job.
# The "repo-hygiene:" messages are parsed by .github/scripts/ci-report/ (keep them stable).
set -uo pipefail

status=0

# 1. IDE files must not be tracked (.gitignore covers .idea/ and *.iml).
while IFS= read -r f; do
  [ -z "$f" ] && continue
  echo "::error file=$f::repo-hygiene: tracked IDE file: $f"
  status=1
done < <(git ls-files -- '.idea' '*/.idea/*' '*.iml')

# 2. The frontend lives in frontend/ (CI's frontend job only looks at frontend/package.json).
while IFS= read -r f; do
  [ -z "$f" ] && continue
  case "$f" in
    frontend/*) ;;
    *)
      echo "::error file=$f::repo-hygiene: package.json outside frontend/: $f"
      status=1
      ;;
  esac
done < <(git ls-files -- 'package.json' '*/package.json')

# 3. If frontend/ contains code, it must have a package.json (otherwise the frontend job skips).
if git ls-files -- 'frontend' | grep -qv '^frontend/README.md$' \
  && ! git ls-files --error-unmatch frontend/package.json > /dev/null 2>&1; then
  echo "::error file=frontend::repo-hygiene: missing frontend/package.json"
  status=1
fi

if [ "$status" -eq 0 ]; then
  echo "repo-hygiene: OK"
fi
exit "$status"
