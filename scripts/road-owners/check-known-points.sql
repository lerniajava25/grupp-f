-- Known points for the road owner data (docs/api-road-owners.md). Runs against any database with
-- road_segments, with the same rule as RoadSegmentRepository: the nearest segment within 25 m.
-- Prints one line per point; "WRONG" if the answer differs. The same points are checked by
-- RoadOwnerKnownPointsTest on the real migration.
--
-- Each point is the middle of a segment in NVDB data from 2026-12-15 (rounded to 5 decimals,
-- about 1 m), except the lake, which is far from every road.
WITH points(label, latitude, longitude, owner, road_number) AS (VALUES
    ('E6.20, Göteborg',              57.65093, 11.90838, 'STATE',     'E6.20'),
    ('E20, Göteborg',                57.71681, 11.99719, 'STATE',     'E20'),
    ('road 40, Härryda',             57.67463, 12.35046, 'STATE',     '40'),
    ('roads 27/40 shared, Härryda',  57.67846, 12.33071, 'STATE',     '27/40'),
    ('municipal street, Göteborg',   57.68240, 11.87668, 'MUNICIPAL', NULL),
    ('municipal street, Härryda',    57.64749, 12.14553, 'MUNICIPAL', NULL),
    ('private road, Göteborg',       57.81094, 11.98239, 'PRIVATE',   NULL),
    ('private road, Härryda',        57.65536, 12.27952, 'PRIVATE',   NULL),
    ('Delsjön, no road within 25 m', 57.69050, 12.04000, NULL,        NULL)
)
SELECT p.label,
       coalesce(found.owner, 'none') AS owner,
       coalesce(found.road_number, '-') AS road_number,
       CASE WHEN found.owner IS NOT DISTINCT FROM p.owner
                 AND found.road_number IS NOT DISTINCT FROM p.road_number
            THEN 'ok' ELSE 'WRONG' END AS result
FROM points p
LEFT JOIN LATERAL (
    SELECT s.owner, s.road_number
    FROM road_segments s
    WHERE ST_DWithin(s.geom, ST_MakePoint(p.longitude, p.latitude)::geography, 25)
    ORDER BY ST_Distance(s.geom, ST_MakePoint(p.longitude, p.latitude)::geography), s.id
    LIMIT 1
) found ON true
ORDER BY p.label;
