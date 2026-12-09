# Municipality API

Answers one question: **which Swedish municipality is this position in?**
Public, read-only, stores nothing and logs nothing.

Implementation: `se.kommunfix.municipality` (`MunicipalityController` → `MunicipalityService` →
`MunicipalityRepository`). The data lives in the PostgreSQL/PostGIS table `municipalities` (Flyway
migrations `V3__create_municipalities.sql` for the table, `V5__insert_municipalities.sql` for the
rows). `se.kommunfix.cases` uses `MunicipalityService.findAt` to give each new case its
municipality.

The registry holds **Sweden's 290 municipalities** with Lantmäteriet's borders (migration
`V5__insert_municipalities.sql`, see [Data source](#data-source-and-licence)). Every new case gets
its municipality from the same lookup ([api-cases.md](api-cases.md)).

## `POST /api/municipalities/lookup`

The position goes in the body, not in the URL, so it never ends up in browser history, proxy logs
or server logs.

### Request

`Content-Type: application/json`

```json
{ "latitude": 57.6953, "longitude": 11.9922 }
```

| Field | Type | Rules |
|-------|------|-------|
| `latitude` | number | Required, WGS84 decimal degrees, -90 to 90 (south negative). A missing or `null` value is an error, never 0. |
| `longitude` | number | Required, WGS84 decimal degrees, -180 to 180 (west negative). A missing or `null` value is an error, never 0. |

These are the same rules as a case's position ([api-cases.md](api-cases.md)).

### Response `200 OK`

```json
{ "code": "1480", "name": "Göteborg" }
```

| Field | Type | Notes |
|-------|------|-------|
| `code` | string | The four-digit kommunkod. |
| `name` | string | The municipality's name. |

The municipality's contact address is never part of the response.

### How the answer is found

- The municipality whose boundary **covers** the point. A point exactly on a border between two
  municipalities belongs to the one with the lowest code, so the answer is always the same.
- A point outside Sweden's bounding box (latitude 54.9–69.1, longitude 8.6–25.5, rounded outwards
  from the extent Lantmäteriet publishes) is answered 404 **without asking the database**. PostGIS
  cannot convert every point on Earth to the coordinate system the boundaries are stored in
  (SWEREF 99 TM), for example 0° N 105° E, and inside this box it always can.
- No "nearest municipality" rule: a point in no municipality is 404.
- **The territorial sea belongs to the coastal municipality** (see below).

### Decision: a position in the territorial sea belongs to the coastal municipality

Decided 2026-12-09. Lantmäteriet's official municipality borders include Sweden's territorial sea
(about 12 nautical miles out), so a position there is in the coastal municipality, and the lookup
answers it. **Why:** that is how the official borders are drawn, and reports from piers, jetties,
beaches and buoys must get a recipient. The open sea outside the territorial sea is in no
municipality: 404 here, and a case there is refused with 400. Point 27 of the known-point test
(8 km off Varberg) therefore expects Varberg (1383), and point 28 (40 km off Varberg) expects no
municipality.

## Errors

[RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) problem details with
`Content-Type: application/problem+json`, in the same style as the case API: `title` in Swedish,
`detail` in English, `instance` is always `/api/municipalities/lookup`. A position is personal
data: responses never echo it and the backend never logs it.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltig position` | `latitude` or `longitude` is missing, `null` or out of range. `fields` names them, sorted. |
| 400 | `Ogiltig begäran` | The body is missing, is not JSON, or a value has the wrong JSON type (e.g. `"latitude": "abc"`). |
| 404 | `Ingen kommun på platsen` | No municipality covers the position (abroad, or the open sea outside the territorial sea), or it is outside Sweden's bounding box. |

```json
{
  "title": "Ogiltig position",
  "status": 400,
  "detail": "latitude and longitude must be WGS84 decimal degrees within range.",
  "instance": "/api/municipalities/lookup",
  "fields": ["latitude", "longitude"]
}
```

```json
{
  "title": "Ingen kommun på platsen",
  "status": 404,
  "detail": "No Swedish municipality covers this position.",
  "instance": "/api/municipalities/lookup"
}
```

`GET` is not supported (`405`, Spring Boot's default error body), so a position can never be sent
in a URL.

## Example

```bash
curl -sS -X POST http://localhost:8080/api/municipalities/lookup \
  -H 'Content-Type: application/json' -d '{"latitude":57.6953,"longitude":11.9922}'
# {"code":"1480","name":"Göteborg"}
```

## Storage

Table `municipalities` (`V3__create_municipalities.sql`):

| Column | Type | Rule |
|--------|------|------|
| `code` | `varchar(4)` | Primary key, exactly four digits. |
| `name` | `varchar(64)` | Required. |
| `contact_email` | `varchar(254)` | Required. **Must end in `@kommunfix.example`**: the database refuses any real address, so no case can reach a real municipality by mistake. Allowing real addresses needs a new, approved migration. |
| `boundary` | `geometry(MultiPolygon, 3006)` | SWEREF 99 TM (metres), must be a valid geometry. Spatial (GiST) index. |

The boundary is only used inside the database; the Java entity does not map it.

The rows come from `V5__insert_municipalities.sql` (generated, 4.4 MB, one `INSERT` per
municipality). Every contact address is the placeholder `kommun-<code>@kommunfix.example`. A data
update is a **new** migration with the next free number, never an edit of V5.

## Data source and licence

**"Kommun, län och rike Nedladdning", © Lantmäteriet**, licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) under Lantmäteriet's "Användningsvillkor
för värdefulla datamängder". **The data has been processed:**

- the borders are simplified together with `ST_CoverageSimplify` and a **10 m tolerance**, so
  neighbours keep one shared border with no gaps or overlaps;
- coordinates are rounded to 1 m (SWEREF 99 TM, EPSG:3006);
- only the municipality code (`kommunkod`) and short name (`namnkortform`) are kept, and a
  placeholder contact address is added.

The same credit is in the README and in the header of the migration. The raw file is never stored
in the repository.

**Why 10 m:** a coarser tolerance cuts thin border slivers. At 25 m some borders moved up to 608 m;
at 10 m the largest shift is 89 m (most are a few metres) for a 4.4 MB migration instead of 2.6 MB.
Border correctness is the reason SCB's simplified data was not used.

### Regenerating

```bash
scripts/municipalities/generate-migration.sh <path>/kommun-lan-rike_aktuell.zip \
  backend/src/main/resources/db/migration/V<next>__update_municipalities.sql
```

Needs Python 3 (standard library only) and Docker. The script unpacks the zip into a temporary
folder, loads the GeoPackage into a throwaway PostGIS container (the image from
`docker-compose.yml`), applies V1–V4, simplifies, and **refuses to write the file** unless there
are 290 valid rows, no coverage gaps or overlaps, and all 28 known points are right. The same zip
always gives the same file.

**Limitation:** the script writes `INSERT`s for an empty table. Cases reference municipalities by
code, so a later update cannot simply delete and re-insert the rows: it needs an
`INSERT … ON CONFLICT (code) DO UPDATE` form (and a decision for municipalities that disappear).
That is left until a data update is actually needed.

## Checking new boundary data

`scripts/municipalities/check-known-points.sql` runs the 28-point test against any database with
this table, and prints:

- for each point, the expected municipality, the answer, and the nearest municipality with its distance;
- how many points are wrong for the rule "nearest municipality within N metres", for N = 0 to 3,000 m.

```bash
docker compose exec -T db psql -U kommunfix -d kommunfix < scripts/municipalities/check-known-points.sql
```

The points include city centres, harbours, islands, places near the borders with Norway and
Finland, foreign towns and open sea. Their positions are landmark positions, accurate to about
±100 m.

The same 28 points run on every build as `MunicipalityKnownPointsTest`, on the real V5 data.

**Result for Lantmäteriet's borders as in V5 (10 m), 2026-12-09:** **28 of 28 right with N = 0**:
all 21 Swedish points in their municipality, point 27 (territorial sea off Varberg) in Varberg,
and the 6 foreign and open-sea points in none. For points 1–27, Lantmäteriet's raw borders and
the simplified ones at 10, 25, 50 and 100 m all gave the same answers; point 28 was checked at
10 and 25 m.

Earlier result for SCB's simplified boundaries (2026-12-07), with the old 27 points (point 27 then
expected "sea"), why they were not used:

| N (metres) | Swedish points wrong (of 21) | Abroad or sea given a municipality (of 6) |
|-----------:|-----------------------------|-------------------------------------------|
| 0 | 9 | 0 |
| 500 | 6 | 0 |
| 1,000 | 3 | 0 |
| 2,000 | 3 | 1 (Tornio) |
| 3,000 | 1 (Karolinska, at an inner border) | 2 (Tornio, Halden) |
