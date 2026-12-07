# Municipality API

Answers one question: **which Swedish municipality is this position in?**
Public, read-only, stores nothing and logs nothing.

Implementation: `se.kommunfix.municipality` (`MunicipalityController` → `MunicipalityService` →
`MunicipalityRepository`). The data lives in the PostgreSQL/PostGIS table `municipalities` (Flyway
migration `V3__create_municipalities.sql`).

> **The registry has no rows yet.** Until boundary data is added, `POST /api/municipalities/lookup`
> answers **404 for every position**. This is deliberate, not a bug.
>
> **Why:** the only free boundary file we could test, SCB's "Digitala gränser" (CC0), is too
> simplified for a point lookup. In a 27-point test it put Gamla stan, Västra hamnen, Kalmar castle
> and 6 other Swedish places in no municipality, and Karolinska sjukhuset (Solna) in Stockholm.
> Taking "the nearest municipality within N metres" did not help: an N large enough for the coast
> (2.6 km) also made Tornio (Finland) and Halden (Norway) Swedish. SCB warns about this itself:
> "Gränserna är inte lämpliga för analyser."
>
> **Next:** Lantmäteriet's municipality boundaries ("Kommun, län och rike") have been ordered. When
> they arrive they are checked against the same 27 points (see [Checking new data](#checking-new-boundary-data))
> and added as their own migration.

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

## Errors

[RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) problem details with
`Content-Type: application/problem+json`, in the same style as the case API: `title` in Swedish,
`detail` in English, `instance` is always `/api/municipalities/lookup`. A position is personal
data: responses never echo it and the backend never logs it.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltig position` | `latitude` or `longitude` is missing, `null` or out of range. `fields` names them, sorted. |
| 400 | `Ogiltig begäran` | The body is missing, is not JSON, or a value has the wrong JSON type (e.g. `"latitude": "abc"`). |
| 404 | `Ingen kommun på platsen` | No municipality covers the position, or it is outside Sweden's bounding box. Today: every position (no data yet). |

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
# Today: 404 "Ingen kommun på platsen" (no data yet).
# With boundary data: {"code":"1480","name":"Göteborg"}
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

## Checking new boundary data

`scripts/municipalities/check-known-points.sql` runs the 27-point test against any database with
this table, and prints:

- for each point, the expected municipality, the answer, and the nearest municipality with its distance;
- how many points are wrong for the rule "nearest municipality within N metres", for N = 0 to 3,000 m.

```bash
docker compose exec -T db psql -U kommunfix -d kommunfix < scripts/municipalities/check-known-points.sql
```

The points include city centres, harbours, islands, places near the borders with Norway and
Finland, foreign towns and open sea. Their positions are landmark positions, accurate to about
±100 m.

Result for SCB's simplified boundaries (2026-12-07):

| N (metres) | Swedish points wrong (of 21) | Abroad or sea given a municipality (of 6) |
|-----------:|-----------------------------|-------------------------------------------|
| 0 | 9 | 0 |
| 500 | 6 | 0 |
| 1,000 | 3 | 0 |
| 2,000 | 3 | 1 (Tornio) |
| 3,000 | 1 (Karolinska, at an inner border) | 2 (Tornio, Halden) |

**Data source credit:** when Lantmäteriet's boundaries are added, their licence must be credited
here and in the README. Lantmäteriet's download catalogue lists the dataset as `CC-BY-4.0`
(credit: "© Lantmäteriet"); the terms are confirmed when the data arrives.
