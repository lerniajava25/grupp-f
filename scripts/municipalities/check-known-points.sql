-- Checks municipality boundary data against 28 known points (blocks D1 and D2).
--
-- What it does: for each point it shows the municipality that should contain it, the one the
-- data puts it in, and the nearest municipality with its distance in metres. The last query sums
-- up how many points are wrong for several values of N in the rule "if no municipality covers
-- the point, take the nearest one within N metres".
--
-- Run it against any database with the table from V3__create_municipalities.sql, for example
-- the local one:
--   docker compose exec -T db psql -U kommunfix -d kommunfix < scripts/municipalities/check-known-points.sql
-- It only reads (a temporary table disappears when the session ends).
--
-- The points are landmark positions, accurate to about +/- 100 m. 'ABROAD' and 'SEA' points
-- must get no municipality. A position in the territorial sea belongs to the coastal
-- municipality, as in Lantmäteriet's official borders (decided 2026-12-09): point 27 expects
-- Varberg, point 28 lies outside the territorial sea. Results: SCB's simplified boundaries
-- (2026-12-07) got 9 of 21 Swedish points wrong with N = 0; Lantmäteriet's boundaries as in
-- migration V5 (10 m simplification) get all 28 right with N = 0 (docs/api-municipalities.md).
-- scripts/municipalities/generate-migration.sh refuses to write a migration with any WRONG.

CREATE TEMPORARY TABLE known_points (n int, label text, latitude float8, longitude float8, expected text);
INSERT INTO known_points VALUES
    ( 1, 'Stockholm, Gamla stan (Stortorget)',           59.3251, 18.0707, '0180'),
    ( 2, 'Malmö, Västra hamnen (Turning Torso)',          55.6131, 12.9763, '1280'),
    ( 3, 'Smögen harbour (Sotenäs)',                      58.3540, 11.2190, '1427'),
    ( 4, 'Haparanda centre (border with Finland)',        65.8355, 24.1368, '2583'),
    ( 5, 'Riksgränsen (border with Norway, Kiruna)',      68.4256, 18.1295, '2584'),
    ( 6, 'Strömstad centre',                              58.9367, 11.1712, '1486'),
    ( 7, 'Karolinska sjukhuset (Solna, near Stockholm)',  59.3502, 18.0333, '0184'),
    ( 8, 'Friends Arena (Solna)',                         59.3727, 18.0004, '0184'),
    ( 9, 'Kista centrum (Stockholm)',                     59.4033, 17.9443, '0180'),
    (10, 'Danderyds sjukhus (Danderyd)',                  59.3920, 18.0420, '0162'),
    (11, 'Arlanda airport (Sigtuna)',                     59.6498, 17.9238, '0191'),
    (12, 'Liseberg (Göteborg)',                           57.6953, 11.9922, '1480'),
    (13, 'Mölndal centrum (near Göteborg)',               57.6559, 12.0139, '1481'),
    (14, 'Lund cathedral',                                55.7047, 13.1935, '1281'),
    (15, 'Uppsala cathedral',                             59.8581, 17.6331, '0380'),
    (16, 'Lernacken, Öresund bridge (Malmö, coast)',      55.5651, 12.9026, '1280'),
    (17, 'Visby harbour (Gotland)',                       57.6390, 18.2860, '0980'),
    (18, 'Kalmar castle (coast)',                         56.6589, 16.3561, '0880'),
    (19, 'Ystad harbour',                                 55.4280, 13.8240, '1286'),
    (20, 'Gröna Lund, Djurgården (Stockholm, island)',    59.3233, 18.0961, '0180'),
    (21, 'Lidingö centrum (island)',                      59.3667, 18.1333, '0186'),
    (22, 'Tornio, Finland (1.5 km from Haparanda)',       65.8481, 24.1466, 'ABROAD'),
    (23, 'Halden, Norway (near Strömstad)',               59.1243, 11.3875, 'ABROAD'),
    (24, 'Copenhagen, Denmark',                           55.6761, 12.5683, 'ABROAD'),
    (25, 'Oslo, Norway',                                  59.9139, 10.7522, 'ABROAD'),
    (26, 'Baltic Sea, far out (89 km from Gotland)',      56.5000, 19.5000, 'SEA'),
    (27, 'Kattegatt, 8 km off Varberg (territorial sea)', 57.1000, 12.1000, '1383'),
    (28, 'Kattegatt, 40 km off Varberg (open sea)',       57.1000, 11.5800, 'SEA');

\echo
\echo 'Per point (covered = what POST /api/municipalities/lookup answers today):'
WITH p AS (
    SELECT k.*, ST_Transform(ST_SetSRID(ST_MakePoint(longitude, latitude), 4326), 3006) AS point
    FROM known_points k
)
SELECT n, label, expected,
       coalesce((SELECT code FROM municipalities m WHERE ST_Covers(m.boundary, p.point)
                 ORDER BY code LIMIT 1), '-') AS covered,
       (SELECT code || ' at ' || round(ST_Distance(m.boundary, p.point)) || ' m'
        FROM municipalities m ORDER BY ST_Distance(m.boundary, p.point), code LIMIT 1) AS nearest,
       CASE WHEN coalesce((SELECT code FROM municipalities m WHERE ST_Covers(m.boundary, p.point)
                           ORDER BY code LIMIT 1), '-')
                 = CASE WHEN expected IN ('ABROAD', 'SEA') THEN '-' ELSE expected END
            THEN 'ok' ELSE 'WRONG' END AS result
FROM p ORDER BY n;

\echo 'Errors for the rule "nearest municipality within N metres":'
WITH p AS (
    SELECT k.*, ST_Transform(ST_SetSRID(ST_MakePoint(longitude, latitude), 4326), 3006) AS point
    FROM known_points k
), r AS (
    SELECT p.n, p.label, p.expected, d.max_distance,
           (SELECT code FROM municipalities m WHERE ST_DWithin(m.boundary, p.point, d.max_distance)
            ORDER BY ST_Distance(m.boundary, p.point), code LIMIT 1) AS got
    FROM p CROSS JOIN (VALUES (0), (500), (1000), (2000), (3000)) AS d(max_distance)
)
SELECT max_distance AS n_metres,
       count(*) FILTER (WHERE expected NOT IN ('ABROAD', 'SEA') AND got IS DISTINCT FROM expected)
           AS swedish_points_wrong,
       count(*) FILTER (WHERE expected IN ('ABROAD', 'SEA') AND got IS NOT NULL)
           AS abroad_or_sea_given_a_municipality,
       string_agg(label, '; ' ORDER BY n) FILTER (
           WHERE (expected NOT IN ('ABROAD', 'SEA') AND got IS DISTINCT FROM expected)
              OR (expected IN ('ABROAD', 'SEA') AND got IS NOT NULL)) AS which
FROM r GROUP BY max_distance ORDER BY max_distance;
