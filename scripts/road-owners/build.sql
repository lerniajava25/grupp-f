-- Builds road_segments from Trafikverket's NVDB layers (see generate-migration.sh), inside the
-- throwaway database. Input: municipalities (V3 + V5), raw_vaghallare (NVDB_DK_O_2_Vaghallare) and
-- raw_vagnummer (NVDB_DK_O_111_Vagnummer), both still in SWEREF 99 TM (EPSG:3006).
--
-- Both layers are linear references on NVDB's road links: a row covers the part of the link
-- ELEMENT_ID between START_MEASURE and END_MEASURE (0..1 along the link). A road owner row can
-- span several road numbers, so it is cut where a road number starts or ends; each piece gets
-- every number that covers all of it, joined with "/" (e.g. "27/40" where two roads share it).

-- Road number as written on signs: E6, E6.20, 40, 574.01.
CREATE FUNCTION road_label(europavag text, huvudnummer integer, undernummer integer)
RETURNS text LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE WHEN europavag = 'Ja' THEN 'E' ELSE '' END
        || huvudnummer
        || CASE WHEN coalesce(undernummer, 0) <> 0 THEN '.' || lpad(undernummer::text, 2, '0') ELSE '' END
$$;

CREATE TABLE pieces AS
WITH owners AS (
    SELECT id, element_id, start_measure AS s, end_measure AS e, geom,
           CASE vaghallartyp
               WHEN 'statlig'  THEN 'STATE'
               WHEN 'kommunal' THEN 'MUNICIPAL'
               WHEN 'enskild'  THEN 'PRIVATE'
           END AS owner  -- any other value: NULL, an unknown owner
    FROM raw_vaghallare
    WHERE end_measure > start_measure
),
breaks AS (
    SELECT o.id, b.m
    FROM owners o
    CROSS JOIN LATERAL (
        SELECT o.s AS m
        UNION SELECT o.e
        UNION SELECT v.start_measure FROM raw_vagnummer v
              WHERE v.element_id = o.element_id AND v.start_measure > o.s AND v.start_measure < o.e
        UNION SELECT v.end_measure FROM raw_vagnummer v
              WHERE v.element_id = o.element_id AND v.end_measure > o.s AND v.end_measure < o.e
    ) b
),
intervals AS (
    SELECT id, m AS a, lead(m) OVER (PARTITION BY id ORDER BY m) AS b FROM breaks
)
SELECT o.owner,
       (SELECT string_agg(label, '/' ORDER BY label NOT LIKE 'E%', length(label), label)
        FROM (SELECT DISTINCT road_label(v.europavag, v.huvudnummer, v.undernummer) AS label
              FROM raw_vagnummer v
              WHERE v.element_id = o.element_id
                AND v.start_measure <= i.a + 1e-12 AND v.end_measure >= i.b - 1e-12) n) AS road_number,
       ST_LineSubstring(o.geom,
                        greatest(0, least(1, (i.a - o.s) / (o.e - o.s))),
                        greatest(0, least(1, (i.b - o.s) / (o.e - o.s)))) AS geom
FROM owners o
JOIN intervals i ON i.id = o.id
WHERE i.b IS NOT NULL AND i.b - i.a > 1e-12;

-- Only pieces that touch the municipalities we cover.
DELETE FROM pieces p
WHERE NOT EXISTS (SELECT 1 FROM municipalities m
                  WHERE m.name IN ('Göteborg', 'Härryda') AND ST_Intersects(m.boundary, p.geom));

-- WGS84 rounded to 6 decimals (about 0.1 m); pieces that collapse to a point are dropped.
CREATE TABLE road_segments AS
SELECT row_number() OVER (ORDER BY owner, road_number, ST_AsText(g, 6)) AS id,
       owner, road_number, g::geography AS geom
FROM (SELECT owner, road_number,
             ST_RemoveRepeatedPoints(ST_SnapToGrid(ST_Transform(geom, 4326), 0.000001)) AS g
      FROM pieces) r
WHERE ST_NPoints(g) >= 2;

CREATE INDEX road_segments_geom_gix ON road_segments USING gist (geom);
