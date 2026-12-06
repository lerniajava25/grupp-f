# Case API

A case is one reported problem: title, description, category, position and the stored image. In
this version a case can be **created**, **read by id**, **approved and sent** (submit), **sent
again** after a failed delivery (retry), and its **history** can be read. There is no list,
editing of drafts or delete yet, and no owner (that comes with login).

Implementation: `se.kommunfix.cases` (`CaseController` → `CaseService`, `CaseSubmissionController`
→ `CaseSubmissionService` → `CaseRepository`), stored in the PostgreSQL tables `cases` (Flyway
migration `V1__create_cases.sql`) and `case_events` (`V2__create_case_events.sql`). Sending goes
through the `CaseSender` interface in `se.kommunfix.notification`; today the only implementation
is a [simulated recipient](#the-simulated-recipient).

## Status flow

```
DRAFT ──submit──▶ SUBMITTED ──delivered──▶ SENT
                      │
                      └──not delivered──▶ DELIVERY_FAILED ──retry, delivered──▶ SENT
                                               ▲      │
                                               └──────┘ retry, not delivered
```

The allowed changes are defined in one place, `CaseStatus.canChangeTo`; every change goes through
it and adds a row to the history. `SUBMITTED` only exists for an instant: submit sends right away,
so the response already has `SENT` or `DELIVERY_FAILED`. A case gets **at most 3 delivery
attempts** in total (the submit plus two retries; `Case.MAX_DELIVERY_ATTEMPTS`), counted from the
history: every `SENT` or `DELIVERY_FAILED` event is one attempt.

## `POST /api/cases`

Creates a new case. A new case always has status `DRAFT`.

### Request

`Content-Type: application/json`

```json
{
  "title": "Trasig gatlykta",
  "category": "Gatubelysning",
  "description": "Lyktan vid gångvägen lyser inte.",
  "latitude": 57.7066,
  "longitude": 11.9668,
  "imageKey": "00000000-0000-4000-8000-000000000001"
}
```

| Field | Type | Rules |
|-------|------|-------|
| `title` | string | Required, not blank, at most 100 characters. |
| `category` | string | Required. One of the Swedish category names: `Gator och vägar`, `Gatubelysning`, `Parker och grönområden`, `Träd och vegetation`, `Klotter och skadegörelse`, `Nedskräpning och avfall`, `Skyltar och trafiksignaler`, `Vatten och avlopp`, `Snö och halka`, `Övrigt` (the same names as `suggestion.category` in [api-images.md](api-images.md)). Case and surrounding spaces are ignored; the enum name (`STREET_LIGHTING`) is also accepted. |
| `description` | string | Required, not blank, at most 1000 characters. |
| `latitude` | number | Required, WGS84 decimal degrees, -90 to 90 (south negative). A missing or `null` value is an error, never 0. |
| `longitude` | number | Required, WGS84 decimal degrees, -180 to 180 (west negative). A missing or `null` value is an error, never 0. |
| `imageKey` | string | Required, a UUID (`xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`): the `objectKey` from `POST /api/images/analyze`. Only the format is checked; whether the image exists is not checked yet. |

`id`, `status` and `createdAt` are set by the backend. If the client sends them, they are ignored.

### Response `201 Created`

`Location: /api/cases/{id}` and the case as the body (see [the case object](#the-case-object)).

## `GET /api/cases/{id}`

Returns one case. `200 OK` with [the case object](#the-case-object).

## `POST /api/cases/{id}/submit`

The user approves a `DRAFT` case. It becomes `SUBMITTED` and is sent right away. No request body.

`200 OK` with [the case object](#the-case-object), whose `status` is `SENT` if it was delivered or
`DELIVERY_FAILED` if not. A failed delivery is **not** an HTTP error: the case was stored and can be
retried. `409` if the case is not a `DRAFT` (e.g. already sent), `404` for an unknown id.

## `POST /api/cases/{id}/retry`

Sends a `DELIVERY_FAILED` case again. No request body.

`200 OK` with the case: `SENT`, or still `DELIVERY_FAILED` (the history gets another
`DELIVERY_FAILED` row). `409 Otillåten statusändring` if the case is not `DELIVERY_FAILED`;
`409 Inga fler leveransförsök` if it has already had 3 attempts (the case stays
`DELIVERY_FAILED`); `404` for an unknown id.

Two requests for the same case at the same time are handled one after the other (the case's row is
locked while it is sent), so a case is never sent twice.

## `GET /api/cases/{id}/events`

The case's history, oldest first: one row when it was created and one for every status it got.

```json
[
  { "status": "DRAFT", "occurredAt": "2026-12-06T10:00:00.123456Z" },
  { "status": "SUBMITTED", "occurredAt": "2026-12-06T10:05:00.000001Z" },
  { "status": "DELIVERY_FAILED", "occurredAt": "2026-12-06T10:05:00.000412Z" },
  { "status": "SENT", "occurredAt": "2026-12-06T10:20:00.512000Z" }
]
```

`occurredAt` is an ISO-8601 instant in UTC, microsecond precision. `404` for an unknown id, `400`
for an id that is not a UUID.

## The case object

```json
{
  "id": "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c",
  "title": "Trasig gatlykta",
  "category": "Gatubelysning",
  "description": "Lyktan vid gångvägen lyser inte.",
  "latitude": 57.7066,
  "longitude": 11.9668,
  "imageKey": "00000000-0000-4000-8000-000000000001",
  "status": "DRAFT",
  "createdAt": "2026-12-05T22:25:20.191077Z"
}
```

| Field | Type | Notes |
|-------|------|-------|
| `id` | string (UUID) | Generated by the backend. |
| `title`, `description` | string | As sent. |
| `category` | string | Swedish category name (always the exact name from the list above). |
| `latitude`, `longitude` | number | WGS84 decimal degrees. |
| `imageKey` | string (UUID) | Key of the image in private storage. |
| `status` | string | `DRAFT`, `SUBMITTED`, `SENT` or `DELIVERY_FAILED` (see [status flow](#status-flow)). |
| `createdAt` | string | ISO-8601 instant in UTC, microsecond precision. |

## Errors

Errors are [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) problem details with
`Content-Type: application/problem+json`. `title` is Swedish (can be shown to users), `detail` is
English (for developers). Responses never echo what the client sent, and the backend never logs
field values: descriptions and positions can be personal data.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltigt ärende` | One or more fields are missing or invalid. `fields` names them. |
| 400 | `Ogiltig begäran` | The body is missing, is not JSON, or a value has the wrong JSON type (e.g. `"latitude": "abc"`). |
| 400 | `Ogiltigt id` | Any `/api/cases/{id}...` path with an id that is not a UUID. |
| 404 | `Ärendet finns inte` | Any `/api/cases/{id}...` path with an unknown id. |
| 409 | `Otillåten statusändring` | Submit of a case that is not `DRAFT`, or retry of a case that is not `DELIVERY_FAILED`. `currentStatus` says what it is. |
| 409 | `Inga fler leveransförsök` | Retry after the last allowed delivery attempt. `maxAttempts` is the limit; the case stays `DELIVERY_FAILED`. |

### Invalid fields

```json
{
  "title": "Ogiltigt ärende",
  "status": 400,
  "detail": "One or more fields are missing or invalid.",
  "instance": "/api/cases",
  "fields": ["description", "imageKey", "latitude", "longitude", "title"]
}
```

`fields` lists each invalid field once, by its JSON name, sorted alphabetically. It has no
messages: the frontend maps each field to its own text, using the rules in the request table.
The possible names are `title`, `category`, `description`, `latitude`, `longitude` and `imageKey`.

An **unknown category** gives the same problem with `"fields": ["category"]`, but only once every
other field is valid (the category name is checked after the field rules). A missing or blank
`category` is reported together with the other fields.

### Other problems

```json
{
  "title": "Ogiltig begäran",
  "status": 400,
  "detail": "The request body must be a JSON object with the documented fields.",
  "instance": "/api/cases"
}
```

```json
{
  "title": "Ogiltigt id",
  "status": 400,
  "detail": "The case id must be a UUID.",
  "instance": "/api/cases"
}
```

```json
{
  "title": "Ärendet finns inte",
  "status": 404,
  "detail": "No case with this id.",
  "instance": "/api/cases/00000000-0000-4000-8000-00000000ffff"
}
```

```json
{
  "title": "Otillåten statusändring",
  "status": 409,
  "detail": "A SENT case cannot become SUBMITTED.",
  "instance": "/api/cases/870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c/submit",
  "currentStatus": "SENT"
}
```

```json
{
  "title": "Inga fler leveransförsök",
  "status": 409,
  "detail": "The case has already had 3 delivery attempts, the maximum.",
  "instance": "/api/cases/870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c/retry",
  "currentStatus": "DELIVERY_FAILED",
  "maxAttempts": 3
}
```

`instance` is the request path, except for `Ogiltigt id`, where the path is not a valid id and is
therefore not echoed (`/api/cases` instead). There is no `type` field, which in RFC 7807 means
`about:blank`: the `title` and `status` say everything.

Requests that Spring rejects before they reach the case API, such as a wrong `Content-Type`
(`415`) or a wrong HTTP method (`405`), get Spring Boot's default error body
(`{"timestamp", "status", "error", "path"}`), not a problem detail.

## Examples

Start the database and the backend first (README, "From the command line").

```bash
# Create a case (201, Location header)
curl -sS -i -X POST http://localhost:8080/api/cases \
  -H 'Content-Type: application/json' \
  -d '{"title":"Trasig gatlykta","category":"Gatubelysning",
       "description":"Lyktan vid gångvägen lyser inte.",
       "latitude":57.7066,"longitude":11.9668,
       "imageKey":"00000000-0000-4000-8000-000000000001"}'

# Read it back (use the id from the Location header)
curl -sS http://localhost:8080/api/cases/<id>

# Approve and send it (200, "status": "SENT")
curl -sS -X POST http://localhost:8080/api/cases/<id>/submit

# Its history
curl -sS http://localhost:8080/api/cases/<id>/events

# Submitting again is 409 "Otillåten statusändring"
curl -sS -X POST http://localhost:8080/api/cases/<id>/submit

# Retry (only for a DELIVERY_FAILED case; start the backend with NOTIFICATION_SIMULATE_FAILURE=true
# to get one)
curl -sS -X POST http://localhost:8080/api/cases/<id>/retry

# 400 with the invalid fields
curl -sS -X POST http://localhost:8080/api/cases \
  -H 'Content-Type: application/json' -d '{"title":"","latitude":91}'
```

## Storage

Table `cases` (`backend/src/main/resources/db/migration/V1__create_cases.sql`): all columns are
`NOT NULL`; `category` and `status` hold the enum names (`STREET_LIGHTING`, `DRAFT`), not the
Swedish names; the database also checks the latitude/longitude ranges and the status values.
The position is two plain `double precision` columns for now; a PostGIS geometry comes later.

Table `case_events` (`V2__create_case_events.sql`): one row per history entry (`case_id`,
`status`, `occurred_at`), only ever inserted. `case_id` references `cases` with `ON DELETE
CASCADE`, so deleting a case also deletes its history. The database checks the status values.
V2 gave every case that existed before it a `DRAFT` row at its `created_at`.

## The simulated recipient

There is no real email yet. `SimulatedCaseSender` (`se.kommunfix.notification`) "delivers" a case
by writing one log line with the case id and a placeholder address, never the case content:

```
Case 870fd6b4-… delivered to arenden@kommun.example (simulated, nothing was sent)
```

| Property | Environment variable | Default |
|----------|---------------------|---------|
| `kommunfix.notification.simulated.recipient` | `NOTIFICATION_RECIPIENT` | `arenden@kommun.example` (must be a valid address, or the backend does not start) |
| `kommunfix.notification.simulated.fail-deliveries` | `NOTIFICATION_SIMULATE_FAILURE` | `false`; `true` makes every delivery fail, to try `DELIVERY_FAILED` and retry by hand |

A real sender will be a second `CaseSender` implementation, with the recipient taken from the
municipality registry; the case API does not change for that.

## Limitations

- **Sending happens inside the database transaction.** The case's row stays locked while the
  sender runs, and if the commit fails after a successful delivery (e.g. the database goes away
  at that moment), the recipient has the case but the database still says it was never sent; a
  retry could then send it twice. With the simulated sender this cannot happen in practice. Before
  a real email sender, the plan is an **outbox**: submit only stores the case as `SUBMITTED` plus a
  "to send" row in the same transaction, and a separate worker sends and records `SENT` or
  `DELIVERY_FAILED`. That also keeps slow email servers out of the HTTP request.
- Retries are manual (`POST .../retry`); nothing retries automatically.
- There is no owner check yet: anyone who knows a case id can submit, retry or read its history.
  That comes with login.
