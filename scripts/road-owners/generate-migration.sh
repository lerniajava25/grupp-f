#!/usr/bin/env bash
# Generates the Flyway migration with the road owners (väghållare) and road numbers of every road
# in Göteborg and Härryda, from Trafikverket's NVDB county package (GeoPackage, EPSG:3006). See
# docs/api-road-owners.md.
#
# Usage, from the repository root:
#   scripts/road-owners/generate-migration.sh <Västra_Götalands_län_GeoPackage.zip> <output.sql>
# A later data update must go into a NEW migration with the next free number (AGENTS.md 4a); it
# then only needs the INSERTs (after emptying the table), not the CREATE statements.
#
# Needs: bash, unzip, openssl, shasum, Docker. Never copies the raw data into the repository: the
# GeoPackage is unpacked into a temporary folder and loaded into a throwaway PostGIS container (the
# image from docker-compose.yml) with GDAL's ogr2ogr (a pinned GDAL image). Both are removed at the
# end. Only geometry, road owner type and road number are kept; the file is only written if every
# check passes (known points in check-known-points.sql).
set -euo pipefail

GDAL_IMAGE="ghcr.io/osgeo/gdal:ubuntu-small-3.13.4@sha256:8e046b5a136714258d371e3b6b56a231832654ed05bf101a116d92db1effa1bf"
MUNICIPALITIES="'Göteborg', 'Härryda'"
ROWS_PER_INSERT=1000
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
ZIP="${1:?usage: generate-migration.sh <county GeoPackage zip> <output.sql>}"
OUT="${2:?usage: generate-migration.sh <county GeoPackage zip> <output.sql>}"
IMAGE="$(sed -n 's/^ *image: *\(postgis\/postgis:[^ ]*\).*/\1/p' "$ROOT/docker-compose.yml" | head -1)"
[ -n "$IMAGE" ] || { echo "No postgis image found in docker-compose.yml" >&2; exit 1; }

WORK="$(mktemp -d)"
NAME="kommunfix-road-owners-$$"
PASSWORD="$(openssl rand -hex 16)"
cleanup() {
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    docker network rm "$NAME" >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
trap cleanup EXIT

psql_in() {
    docker exec -i "$NAME" psql -h 127.0.0.1 -U kommunfix -d kommunfix -v ON_ERROR_STOP=1 -q "$@"
}
query() {
    docker exec -i "$NAME" psql -h 127.0.0.1 -U kommunfix -d kommunfix -v ON_ERROR_STOP=1 -At -c "$1"
}

echo "Unpacking $ZIP"
# The C locale: the names in the archive are not valid UTF-8, and grep skips such lines otherwise.
GPKG_COUNT="$(unzip -Z1 "$ZIP" | LC_ALL=C grep -c '\.gpkg$' || true)"
[ "$GPKG_COUNT" = 1 ] || { echo "Expected exactly one .gpkg in the archive, found $GPKG_COUNT" >&2; exit 1; }
# Streamed under a plain name: the name in the archive has non-ASCII letters that unzip cannot
# always write.
unzip -p "$ZIP" '*.gpkg' > "$WORK/nvdb.gpkg"
SNAPSHOT="$(unzip -p "$ZIP" 'Leveransinformation*' | tr -d '\r' \
    | LC_ALL=C sed -n 's/^Betraktelsedatum: *\([0-9-]*\).*/\1/p' | head -1)"
[ -n "$SNAPSHOT" ] || { echo "No Betraktelsedatum in the delivery information" >&2; exit 1; }
SHA256="$(shasum -a 256 "$ZIP" | cut -d' ' -f1)"

echo "Starting a throwaway $IMAGE"
docker network create "$NAME" >/dev/null
docker run -d --rm --name "$NAME" --network "$NAME" -e POSTGRES_USER=kommunfix \
    -e POSTGRES_DB=kommunfix -e POSTGRES_PASSWORD="$PASSWORD" "$IMAGE" >/dev/null
# The image first runs a temporary server on a socket only, then restarts. TCP answers only once
# the final server is up.
for _ in $(seq 1 120); do
    docker exec "$NAME" pg_isready -h 127.0.0.1 -U kommunfix -d kommunfix >/dev/null 2>&1 && break
    sleep 1
done
docker exec "$NAME" pg_isready -h 127.0.0.1 -U kommunfix -d kommunfix >/dev/null

echo "Loading the municipality borders (V3, V5)"
for migration in "$ROOT"/backend/src/main/resources/db/migration/V[35]__*.sql; do
    psql_in < "$migration" 2>&1 | grep -v 'already exists, skipping' || true
done
EXTENT="$(query "SELECT concat_ws(' ', floor(ST_XMin(e)), floor(ST_YMin(e)), ceil(ST_XMax(e)), ceil(ST_YMax(e)))
                 FROM (SELECT ST_Extent(boundary) AS e FROM municipalities WHERE name IN ($MUNICIPALITIES)) x")"
[ -n "$EXTENT" ] || { echo "Göteborg and Härryda not found in the municipalities" >&2; exit 1; }

for layer in NVDB_DK_O_2_Vaghallare:raw_vaghallare NVDB_DK_O_111_Vagnummer:raw_vagnummer; do
    echo "Loading ${layer%%:*} inside $EXTENT (EPSG:3006)"
    # shellcheck disable=SC2086 # EXTENT is four numbers
    docker run --rm --network "$NAME" -v "$WORK":/data:ro "$GDAL_IMAGE" \
        ogr2ogr -f PostgreSQL \
        "PG:host=$NAME user=kommunfix dbname=kommunfix password=$PASSWORD" \
        /data/nvdb.gpkg "${layer%%:*}" -nln "${layer##*:}" -spat $EXTENT \
        -lco GEOMETRY_NAME=geom -nlt LINESTRING -dim XY 2>&1 | grep -v '^Warning 6: Progress' || true
done

echo "Building road_segments (a few minutes)"
psql_in < "$HERE/build.sql"

QUALITY="$(query "
    SELECT concat_ws(' ',
        (SELECT count(*) FROM road_segments),
        (SELECT count(*) FROM road_segments WHERE owner = 'STATE'),
        (SELECT count(*) FROM road_segments WHERE owner = 'MUNICIPAL'),
        (SELECT count(*) FROM road_segments WHERE owner = 'PRIVATE'),
        (SELECT count(*) FROM road_segments WHERE owner IS NULL),
        (SELECT count(*) FROM road_segments WHERE NOT ST_IsValid(geom::geometry)
                                              OR GeometryType(geom::geometry) <> 'LINESTRING'),
        (SELECT coalesce(max(length(road_number)), 0) FROM road_segments))")"
read -r Q_ROWS Q_STATE Q_MUNICIPAL Q_PRIVATE Q_UNKNOWN Q_INVALID Q_LONGEST <<< "$QUALITY"
echo "Rows $Q_ROWS: state $Q_STATE, municipal $Q_MUNICIPAL, private $Q_PRIVATE, unknown $Q_UNKNOWN;" \
    "invalid $Q_INVALID; longest road number $Q_LONGEST characters"
if [ "$Q_STATE" = 0 ] || [ "$Q_MUNICIPAL" = 0 ] || [ "$Q_PRIVATE" = 0 ] || [ "$Q_INVALID" != 0 ] \
    || [ "$Q_LONGEST" -gt 32 ]; then
    echo "Quality check failed: the migration was NOT written." >&2
    exit 1
fi

echo "Checking the known points"
psql_in < "$HERE/check-known-points.sql" > "$WORK/check.txt"
if grep -q 'WRONG' "$WORK/check.txt"; then
    cat "$WORK/check.txt" >&2
    echo "Known-point check failed: the migration was NOT written." >&2
    exit 1
fi
KNOWN="$(grep -c '| ok' "$WORK/check.txt")"
echo "Known points ok: $KNOWN"

echo "Writing $OUT"
{
    cat <<HEADER
-- Road owners (väghållare) and road numbers in Göteborg and Härryda (se.kommunfix.road), and the
-- road a case is on (se.kommunfix.cases): road cases on state roads go to Trafikverket.
-- The INSERTs are GENERATED: never edit this file. A data update goes into a new migration with
-- the next free number, made by
--   scripts/road-owners/generate-migration.sh <zip> <new migration file>
--
-- Source: NVDB (Nationell vägdatabas), Trafikverket, downloaded from Lastkajen as the county
--   package for Västra Götaland, layers NVDB_DK_O_2_Vaghallare and NVDB_DK_O_111_Vagnummer.
-- Licence: CC0 1.0 (https://creativecommons.org/publicdomain/zero/1.0/).
-- The data has been processed: only road segments that touch Göteborg or Härryda (borders from
--   V5), only the road owner type and road number kept, cut where the road number changes,
--   transformed from SWEREF 99 TM (EPSG:3006) to WGS84 (EPSG:4326) and rounded to 6 decimals.
-- Source file: $(basename "$ZIP"), data as of ${SNAPSHOT},
--   SHA-256 ${SHA256}.
-- Checked before writing: ${Q_ROWS} valid rows (state ${Q_STATE}, municipal ${Q_MUNICIPAL},
--   private ${Q_PRIVATE}), ${KNOWN} known points (scripts/road-owners/check-known-points.sql).

-- One road segment. owner: STATE (statlig, Trafikverket), MUNICIPAL (kommunal) or PRIVATE
-- (enskild); NULL if NVDB gives another type. road_number as on signs, e.g. 'E6', 'E6.20', '40';
-- several numbers that share the road are joined with '/', e.g. '27/40'; NULL for most streets.
-- Stored as geography, so distances are in metres.
CREATE TABLE road_segments (
    id          integer                     NOT NULL,
    owner       varchar(16),
    road_number varchar(32),
    geom        geography(LineString, 4326) NOT NULL,
    CONSTRAINT road_segments_pkey PRIMARY KEY (id),
    CONSTRAINT road_segments_owner_known CHECK (owner IN ('STATE', 'MUNICIPAL', 'PRIVATE'))
);

-- The road at a road case's position, found when the case is created (docs/api-road-owners.md).
-- Both NULL when the category is not about roads or no road is within 25 m. The case keeps them,
-- so its recipient never changes after it is shown, even if the road data is updated.
ALTER TABLE cases ADD COLUMN road_owner varchar(16);
ALTER TABLE cases ADD COLUMN road_number varchar(32);
ALTER TABLE cases
    ADD CONSTRAINT cases_road_owner_known CHECK (road_owner IN ('STATE', 'MUNICIPAL', 'PRIVATE'));

HEADER
    query "
        SELECT 'INSERT INTO road_segments (id, owner, road_number, geom) VALUES' || E'\n'
               || string_agg(format('(%s, %L, %L, ST_GeogFromText(%L))',
                                    id, owner, road_number, ST_AsText(geom, 6)),
                             E',\n' ORDER BY id) || ';'
        FROM road_segments
        GROUP BY (id - 1) / $ROWS_PER_INSERT
        ORDER BY (id - 1) / $ROWS_PER_INSERT"
    cat <<FOOTER

-- Finds the nearest segment without reading every row (after the INSERTs: faster).
CREATE INDEX road_segments_geom_gix ON road_segments USING gist (geom);
FOOTER
} > "$OUT"

echo "Done: $(wc -c < "$OUT" | tr -d ' ') bytes, $Q_ROWS rows"
