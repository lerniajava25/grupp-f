#!/usr/bin/env bash
# Repository layout and database-rule checks (AGENTS.md), run by the `ci` job.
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

# 4. No H2 (AGENTS.md "Database"): DB tests use Testcontainers with the real postgis/postgis image.
while IFS=: read -r f n _; do
  [ -z "$f" ] && continue
  echo "::error file=$f,line=$n::repo-hygiene: H2 dependency in $f:$n"
  status=1
done < <(git grep -nI -e 'com\.h2database' -- 'pom.xml' '*/pom.xml' '*.gradle' '*.gradle.kts' '*.versions.toml')

# 5. Hibernate never creates or changes the schema (only Flyway migrations do): ddl-auto must be
#    validate or none. Also catches the env-var form, placeholder defaults and hbm2ddl.auto.
shopt -s nocasematch
ddl_key='(ddl[-_]auto|hbm2ddl[._]auto)'
ddl_value="[\"']?[[:space:]]*(:|=|,([[:space:]]*\\(\\)[[:space:]]*->)?)[[:space:]]*[\"']?(\\\$\\{[^}:]*:)?(create-drop|create|update)([^[:alnum:]_-]|\$)"
while IFS=: read -r f n line; do
  [ -z "$f" ] && continue
  if [[ "$line" =~ $ddl_key$ddl_value ]]; then
    value="${BASH_REMATCH[5],,}"
    echo "::error file=$f,line=$n::repo-hygiene: forbidden ddl-auto value '$value' in $f:$n"
    status=1
  fi
done < <(git grep -nIiE -e 'ddl[-_]auto|hbm2ddl[._]auto' -- \
  '*.properties' '*.yml' '*.yaml' '*.java' '*.kt' '*.kts' '*.groovy' '*.xml' '*.json' '*.toml' \
  '*.conf' '*.sh' '*.env' '.env*' '*/.env*' '*Dockerfile*')
shopt -u nocasematch

if [ "$status" -eq 0 ]; then
  echo "repo-hygiene: OK"
fi
exit "$status"
