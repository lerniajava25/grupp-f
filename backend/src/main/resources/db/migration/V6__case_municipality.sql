-- Every case belongs to the municipality at its position (se.kommunfix.cases, block D2).
-- New cases get it from the API (a position outside every municipality is refused); cases from
-- before this migration get it here from the borders of V5. The column stays nullable: a case
-- outside every municipality keeps none and is never sent (docs/case-lifecycle.md).
ALTER TABLE cases ADD COLUMN municipality_code varchar(4);
ALTER TABLE cases
    ADD CONSTRAINT cases_municipality_fkey
    FOREIGN KEY (municipality_code) REFERENCES municipalities (code);
CREATE INDEX cases_municipality_code_idx ON cases (municipality_code);

-- Only positions inside Sweden's bounding box (the same box as MunicipalityService): PostGIS
-- cannot convert positions far from Sweden to SWEREF 99 TM, and the migration must not fail on
-- them. A position on a shared border goes to the lowest code, as in the lookup.
UPDATE cases c
SET municipality_code = (
    SELECT m.code
    FROM municipalities m
    WHERE ST_Covers(m.boundary,
                    ST_Transform(ST_SetSRID(ST_MakePoint(c.longitude, c.latitude), 4326), 3006))
    ORDER BY m.code
    LIMIT 1)
WHERE c.latitude BETWEEN 54.9 AND 69.1
  AND c.longitude BETWEEN 8.6 AND 25.5;
