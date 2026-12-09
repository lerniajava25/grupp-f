#!/usr/bin/env bash
# Generates the Flyway migration with Sweden's 290 municipalities from Lantmäteriet's
# "Kommun, län och rike Nedladdning" (GeoPackage, EPSG:3006). See docs/api-municipalities.md.
#
# Usage, from the repository root:
#   scripts/municipalities/generate-migration.sh <kommun-lan-rike_aktuell.zip> [output.sql]
# The output defaults to backend/src/main/resources/db/migration/V5__insert_municipalities.sql.
# A later data update must go into a NEW migration with the next free number (AGENTS.md 4a).
#
# Needs: bash, python3 (standard library only), unzip, openssl, shasum, Docker.
# Never copies the raw data into the repository: it is unpacked into a temporary folder and loaded
# into a throwaway PostGIS container (the same image as docker-compose.yml), both removed at the end.
#
# The borders are simplified together (ST_CoverageSimplify, so neighbours keep one shared border
# and no gaps or overlaps appear) with a 10 m tolerance, and coordinates are rounded to 1 m. The
# file is only written if every check passes: 290 valid rows, no coverage errors, no overlaps, and
# all 28 known points right (check-known-points.sql).
set -euo pipefail

TOLERANCE_METRES=10
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
ZIP="${1:?usage: generate-migration.sh <kommun-lan-rike_aktuell.zip> [output.sql]}"
OUT="${2:-$ROOT/backend/src/main/resources/db/migration/V5__insert_municipalities.sql}"
IMAGE="$(sed -n 's/^ *image: *\(postgis\/postgis:[^ ]*\).*/\1/p' "$ROOT/docker-compose.yml" | head -1)"
[ -n "$IMAGE" ] || { echo "No postgis image found in docker-compose.yml" >&2; exit 1; }

WORK="$(mktemp -d)"
CONTAINER="kommunfix-municipality-generator-$$"
cleanup() {
    docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
trap cleanup EXIT

psql_in() {
    docker exec -i "$CONTAINER" psql -h 127.0.0.1 -U kommunfix -d kommunfix -v ON_ERROR_STOP=1 -q "$@"
}

echo "Unpacking $ZIP"
mkdir "$WORK/data"
unzip -q "$ZIP" -d "$WORK/data"
GPKG_COUNT="$(find "$WORK/data" -name '*.gpkg' | wc -l | tr -d ' ')"
[ "$GPKG_COUNT" = 1 ] || { echo "Expected exactly one .gpkg in the archive, found $GPKG_COUNT" >&2; exit 1; }
GPKG="$(find "$WORK/data" -name '*.gpkg')"
python3 -I "$HERE/gpkg_to_sql.py" "$GPKG" "$WORK/metadata.tsv" > "$WORK/raw.sql"
IFS=$'\t' read -r ROWS NEWEST < "$WORK/metadata.tsv"
SHA256="$(shasum -a 256 "$ZIP" | cut -d' ' -f1)"

echo "Starting a throwaway $IMAGE"
docker run -d --rm --name "$CONTAINER" -e POSTGRES_USER=kommunfix -e POSTGRES_DB=kommunfix \
    -e POSTGRES_PASSWORD="$(openssl rand -hex 16)" "$IMAGE" >/dev/null
# The image first runs a temporary server on a socket only, then restarts. TCP answers only once
# the final server is up.
for _ in $(seq 1 120); do
    docker exec "$CONTAINER" pg_isready -h 127.0.0.1 -U kommunfix -d kommunfix >/dev/null 2>&1 && break
    sleep 1
done
docker exec "$CONTAINER" pg_isready -h 127.0.0.1 -U kommunfix -d kommunfix >/dev/null

echo "Applying V1-V4 and loading the raw data ($ROWS municipalities)"
for migration in "$ROOT"/backend/src/main/resources/db/migration/V[1-4]__*.sql; do
    psql_in < "$migration"
done
psql_in < "$WORK/raw.sql"

echo "Simplifying (coverage, ${TOLERANCE_METRES} m) and rounding to 1 m"
psql_in <<SQL
INSERT INTO municipalities (code, name, contact_email, boundary)
SELECT code, name, 'kommun-' || code || '@kommunfix.example', ST_Multi(ST_ReducePrecision(g, 1))
FROM (SELECT code, name, ST_CoverageSimplify(geom, ${TOLERANCE_METRES}) OVER () AS g FROM lm_raw) s;

SQL

QUALITY="$(docker exec -i "$CONTAINER" psql -h 127.0.0.1 -U kommunfix -d kommunfix -At -v ON_ERROR_STOP=1 -c "
    SELECT (SELECT count(*) FROM municipalities) || ' '
        || (SELECT count(*) FROM municipalities
            WHERE NOT ST_IsValid(boundary) OR GeometryType(boundary) <> 'MULTIPOLYGON') || ' '
        || (SELECT count(*) FROM (SELECT ST_CoverageInvalidEdges(boundary, 1) OVER () AS e
                                  FROM municipalities) t WHERE e IS NOT NULL) || ' '
        || (SELECT count(*) FROM municipalities a JOIN municipalities b
            ON a.code < b.code AND a.boundary && b.boundary AND ST_Overlaps(a.boundary, b.boundary))")"
read -r Q_ROWS Q_INVALID Q_COVERAGE Q_OVERLAPS <<< "$QUALITY"
echo "Rows $Q_ROWS, invalid $Q_INVALID, coverage errors $Q_COVERAGE, overlaps $Q_OVERLAPS"
if [ "$Q_ROWS" != 290 ] || [ "$Q_INVALID" != 0 ] || [ "$Q_COVERAGE" != 0 ] || [ "$Q_OVERLAPS" != 0 ]; then
    echo "Quality check failed: the migration was NOT written." >&2
    exit 1
fi

echo "Checking the 28 known points"
psql_in < "$HERE/check-known-points.sql" > "$WORK/check.txt"
if grep -q 'WRONG' "$WORK/check.txt"; then
    cat "$WORK/check.txt" >&2
    echo "Known-point check failed: the migration was NOT written." >&2
    exit 1
fi
grep -c '| ok' "$WORK/check.txt" | sed 's/^/Known points ok: /'

echo "Writing $OUT"
{
    cat <<HEADER
-- Sweden's 290 municipalities with their borders (se.kommunfix.municipality). GENERATED: never
-- edit this file. A data update goes into a new migration with the next free number, made by
--   scripts/municipalities/generate-migration.sh <zip> <new migration file>
--
-- Source: "Kommun, län och rike Nedladdning", © Lantmäteriet.
-- Licence: CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/), under Lantmäteriet's
--   "Användningsvillkor för värdefulla datamängder".
-- The data has been processed: borders simplified together (ST_CoverageSimplify, ${TOLERANCE_METRES} m
--   tolerance), coordinates rounded to 1 m, only the municipality code (kommunkod) and short name
--   (namnkortform) kept, and a placeholder contact address added (V3 refuses real addresses).
-- Borders include the territorial sea, as in Lantmäteriet's data (docs/api-municipalities.md).
-- Source file: $(basename "$ZIP"), ${ROWS} municipalities, newest version ${NEWEST},
--   SHA-256 ${SHA256}.
-- Checked before writing: ${ROWS} valid rows, no coverage gaps or overlaps, 28 of 28 known points.

HEADER
    docker exec -i "$CONTAINER" psql -h 127.0.0.1 -U kommunfix -d kommunfix -At -v ON_ERROR_STOP=1 -c "
        SELECT format('INSERT INTO municipalities (code, name, contact_email, boundary) VALUES (%L, %L, %L, ST_GeomFromText(%L, 3006));',
                      code, name, contact_email, ST_AsText(boundary))
        FROM municipalities ORDER BY code"
} > "$OUT"

echo "Done: $(wc -c < "$OUT" | tr -d ' ') bytes, $(grep -c '^INSERT' "$OUT") rows"
