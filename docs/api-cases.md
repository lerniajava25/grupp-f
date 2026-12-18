# Case API

A case is one reported problem: title, description, category, position and the stored image. In
this version a case can be **created** (with its **reporter**), **read by id** and **approved**
(submit, once the reporter's **email address is confirmed with a code**, logged in or not), and its
**history** can be read. After submit the backend **delivers it in the background** and retries by
itself; the user never has to act. A case opens only for its reporter: an anonymous reporter
through the **case key** cookie, a logged-in citizen through the account that owns it ([who may
open a case](#who-may-open-a-case)). A citizen can list their own cases, and staff can list the
cases that need attention and send them again. There is no editing of drafts or delete endpoint
yet. A draft that is not submitted within 24 hours is deleted together with its image
([case-lifecycle.md](case-lifecycle.md)). Accounts and login: [api-accounts.md](api-accounts.md).

Implementation: `se.kommunfix.cases` (`CaseController` → `CaseService`, `CaseSubmissionController`
→ `CaseSubmissionService` → `CaseRepository`; the background job `CaseJobs` → `CaseDeliveryService`
and `DraftCleanupService`), stored in the PostgreSQL tables `cases` (Flyway migrations
`V1__create_cases.sql`, `V4__background_delivery.sql`, `V6__case_municipality.sql`,
`V7__reporter_and_email_verification.sql`, `V8__road_owners.sql`,
`V10__case_owner_and_key.sql`) and
`case_events` (`V2__create_case_events.sql`). Every new case belongs to the **municipality at its
position**, found in the municipality registry (`se.kommunfix.municipality`,
[api-municipalities.md](api-municipalities.md)), and is sent to that municipality's contact
address, except **a road case on a state road, which goes to Trafikverket**
([api-road-owners.md](api-road-owners.md)): see [the recipient](#the-recipient). Sending goes through the `CaseSender` interface in `se.kommunfix.notification`; today the
only implementation is a [simulated recipient](#the-simulated-recipient).

## Status flow

```
create (with reporter) ──▶ DRAFT ──code to the reporter's email──▶ code confirmed ──▶ SUBMITTED
```

The reporter confirms their email address before the case is submitted, **logged in or not**:
`POST /api/cases/{id}/verification` mails a six-digit code, and
`POST /api/cases/{id}/verification/confirm` with the right code submits the case. Accounts have no
email verification of their own, so a logged-in citizen gets the code too (decided for the demo,
2026-12-17). After submit:

```
DRAFT ──submit──▶ SUBMITTED ──delivered──▶ SENT
                      │                     ▲
                      │ not delivered       │ delivered
                      ▼                     │
                 DELIVERY_FAILED ───────────┘
                   │      ▲
                   │      └── not delivered, attempts left
                   └── last attempt not delivered ──▶ NEEDS_ATTENTION
```

The allowed changes are defined in one place, `CaseStatus.canChangeTo`; every change goes through
it and adds a row to the history. Submit only stores the case as `SUBMITTED`. A background job
(every 30 seconds) sends it; a case gets **5 delivery attempts** in total, the first right away and
then one after each pause of 1 min, 5 min, 30 min and 2 h (`kommunfix.delivery.pauses`). Every
failed attempt adds a `DELIVERY_FAILED` row to the history. When the last one fails the case
becomes `NEEDS_ATTENTION` and stays there until a person acts (the staff list comes with login).

### What each status means to the user

For the frontend. Every status after submit means the report **was received**: the user never has
to do anything, and there is nothing to press.

| `status` | For the user | Suggested text |
|----------|--------------|----------------|
| `DRAFT` | Not sent yet; the user still has to approve it. | (the approve step) |
| `SUBMITTED` | Received; on its way to the recipient. | Mottaget |
| `DELIVERY_FAILED` | Received; delivery is delayed and retried automatically. | Mottaget. Leveransen till kommunen dröjer, och vi försöker igen automatiskt. |
| `SENT` | Delivered to the recipient. | Skickat till kommunen |

For a case to Trafikverket (`recipient.roadOwner` is `STATE`), say "Trafikverket" instead of
"kommunen".
| `NEEDS_ATTENTION` | Received; staff handle the delivery by hand. | Mottaget. Vi hanterar leveransen manuellt. |

## Who may open a case

| Who creates the case | The case gets | Opened later by |
|----------------------|---------------|-----------------|
| Anyone without an account (or staff, D10) | a **case key**, once, in the `Set-Cookie` of the `201` | the browser that holds the key |
| A logged-in citizen | an **owner**: the account; no key | that account, after logging in |

The key cookie is `KF_CASE_KEY`, `HttpOnly` (scripts cannot read it), `SameSite=Strict`, `Secure`,
`Path=/api/cases/{id}` (it goes only with requests for that case) and lives 30 days. The browser
sends it by itself: the frontend does nothing with it, and must call the API on the same site
(`fetch` with `credentials: "same-origin"`, the default). Only the key's SHA-256 is stored.

`GET /api/cases/{id}`, `GET /api/cases/{id}/events`, `POST /api/cases/{id}/submit`,
`POST /api/cases/{id}/verification` and `POST /api/cases/{id}/verification/confirm` answer
**`404 Ärendet finns inte`** to anyone else, exactly as for an unknown id, so an answer never shows
that a case exists. A lost key (cookies cleared, another device) is a lost case; logging in before
reporting avoids that. Staff do not open cases here (D9), and a case created before V8 has neither
key nor owner and opens for no one (also not for a code). Rules and threats: [security.md](security.md) §4.

A request that carries a session (logged in) and is not `GET` needs the CSRF token
([api-accounts.md](api-accounts.md#csrf-token)); anonymous requests do not.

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
  "imageKey": "00000000-0000-4000-8000-000000000001",
  "reporter": {
    "firstName": "Anna",
    "lastName": "Andersson",
    "email": "anna.andersson@example.se",
    "phone": "070-123 45 67",
    "address": "Storgatan 1, 411 01 Göteborg"
  }
}
```

| Field | Type | Rules |
|-------|------|-------|
| `title` | string | Required, not blank, at most 100 characters. |
| `category` | string | Required. One of the Swedish category names: `Gator och vägar`, `Gatubelysning`, `Parker och grönområden`, `Träd och vegetation`, `Klotter och skadegörelse`, `Nedskräpning och avfall`, `Skyltar och trafiksignaler`, `Vatten och avlopp`, `Snö och halka`, `Övrigt` (the same names as `suggestion.category` in [api-images.md](api-images.md)). Case and surrounding spaces are ignored; the enum name (`STREET_LIGHTING`) is also accepted. |
| `description` | string | Required, not blank, at most 1000 characters. |
| `latitude` | number | Required, WGS84 decimal degrees, -90 to 90 (south negative). A missing or `null` value is an error, never 0. The position must be in a Swedish municipality (see below). |
| `longitude` | number | Required, WGS84 decimal degrees, -180 to 180 (west negative). A missing or `null` value is an error, never 0. |
| `imageKey` | string | Required, a UUID (`xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`): the `objectKey` from `POST /api/images/analyze`. Only the format is checked; whether the image exists is not checked yet. |
| `reporter` | object | Required: who reports the case. Personal data: it goes to the municipality with the case and nowhere else ([security.md](security.md#personal-data-gdpr)). |
| `reporter.firstName` | string | Required, not blank, at most 100 characters, no line breaks or other control characters. |
| `reporter.lastName` | string | Required, the same rules as `firstName`. |
| `reporter.email` | string | Required, one plain address `name@domain.tld`, at most 254 characters: no spaces, quotes, brackets, commas or semicolons. The code is sent here. |
| `reporter.phone` | string | Optional (missing, `null` or blank). Digits, spaces, `+`, `-`, `(` and `)`, 5 to 30 characters. |
| `reporter.address` | string | Optional (missing, `null` or blank). At most 200 characters, no line breaks or other control characters. |

Leading and trailing spaces in the reporter's fields are removed. The reporter is **never in a
response**: not in the case object, not in a problem, not in the history.

`id`, `status`, `createdAt`, `municipality` and `recipient` are set by the backend; so is whether the reporter's
address is confirmed (a client cannot claim it). If the client sends them,
they are ignored.

**The municipality** is the one whose border covers the position, as in
`POST /api/municipalities/lookup`. A position in the **territorial sea** belongs to the coastal
municipality (a report from a pier, jetty, beach or buoy gets a recipient). A position in no
municipality (abroad, or the open sea outside the territorial sea) is refused with
[400 naming `latitude` and `longitude`](#position-in-no-municipality) and nothing is stored.

### The recipient

**For a road category** (`Gator och vägar`, `Gatubelysning`, `Skyltar och trafiksignaler`,
`Snö och halka`) the backend finds the nearest road within 25 m in NVDB's data (only Göteborg and
Härryda for now) and stores its owner and number on the case. On a **state road** the case goes
to **Trafikverket**; on a municipal or private road, with no road within 25 m, or for any other
category, it goes to the municipality. The rules and the data: [api-road-owners.md](api-road-owners.md).
The answer is in `recipient` ([the case object](#the-case-object)), and can be asked before the
case is created with [`POST /api/recipients/lookup`](#post-apirecipientslookup).

### Response `201 Created`

`Location: /api/cases/{id}` and the case as the body (see [the case object](#the-case-object)).
Without a login also `Set-Cookie: KF_CASE_KEY=…; Path=/api/cases/{id}; Max-Age=2592000; Secure;
HttpOnly; SameSite=Strict`. The body is the same either way.

## `GET /api/cases/{id}`

Returns one case. `200 OK` with [the case object](#the-case-object); `404` without the key or
the owning login.

## `POST /api/cases/{id}/verification`

Mails a six-digit code to the reporter's email address. No request body. `202 Accepted` with no
body once the mail server took the mail.

The code is valid for **10 minutes** and works once. Only the newest code of an address works: a new
code replaces the one before. At most **3 code mails per address in 10 minutes** (counted per
address, whatever the case); the fourth is `429` with `Retry-After`. Implementation:
`se.kommunfix.verification` ([security.md](security.md#email-verification)).

| Status | `title` | `reason` | When |
|--------|---------|----------|------|
| 202 | | | The code is on its way. |
| 404 | `Ärendet finns inte` | | Unknown id, or the request has neither the case key nor the owning login ([who may open a case](#who-may-open-a-case)). |
| 409 | `Otillåten statusändring` | | The case is not a `DRAFT` any more (`currentStatus`). |
| 409 | `Ärendet saknar anmälare` | `MISSING_REPORTER` | A case from before reporters (migration V7). |
| 429 | `För många kodmejl, vänta en stund` | `TOO_MANY_CODE_MAILS` | 3 code mails to the address in the last 10 minutes. `Retry-After` gives the seconds until the next is possible. |
| 503 | `Koden kunde inte skickas` | `CODE_MAIL_FAILED` | The mail server did not take the mail. Try again; it counts towards the limit. |

## `POST /api/cases/{id}/verification/confirm`

```json
{ "code": "042917" }
```

`code` is exactly six digits (a string: a leading zero counts). If it is the newest code of the
reporter's address and still valid, the address is **confirmed** and the case is **submitted** in
the same step: `200 OK` with [the case object](#the-case-object), `status` `SUBMITTED`, exactly as
[submit](#post-apicasesidsubmit).

| Status | `title` | `reason` | When | Suggested text |
|--------|---------|----------|------|----------------|
| 200 | | | Confirmed and submitted. | |
| 400 | `Ogiltigt ärende` | | `code` missing or not six digits (`"fields": ["code"]`). Does not count as an attempt. | Skriv in de sex siffrorna från mejlet. |
| 400 | `Fel kod` | `WRONG_CODE` | Not the code. Counts as an attempt. | Fel kod. Kontrollera koden i mejlet och försök igen. |
| 400 | `Koden har gått ut` | `CODE_EXPIRED` | Older than 10 minutes, already used, or no code sent. | Koden har gått ut. Skicka en ny kod. |
| 429 | `För många felaktiga försök` | `TOO_MANY_ATTEMPTS` | The fifth wrong attempt, and every attempt after it: the code no longer works, not even the right one. No `Retry-After`: a new code is needed. | För många felaktiga försök. Skicka en ny kod. |
| 404, 409 | | | As for sending a code. The code is not checked for a case that is not a `DRAFT`. | |

Each code gets **5 attempts**. A new code gets 5 new ones, but there are at most 3 codes in 10
minutes, so at most 15 guesses in 10 minutes for one address.

## `POST /api/cases/{id}/submit`

The user approves a `DRAFT` case whose reporter's address is already confirmed (a logged-in user,
when login comes). No request body. Nothing is sent in the request: the case becomes `SUBMITTED`
and is delivered in the background (see [status flow](#status-flow)). A guest submits through
[confirm](#post-apicasesidverificationconfirm) instead.

`200 OK` with [the case object](#the-case-object), whose `status` is `SUBMITTED`. `403
E-postadressen är inte bekräftad` (`"reason": "EMAIL_NOT_VERIFIED"`) if the reporter's address is
not confirmed: request and confirm a code. `409 Otillåten statusändring` if the case is not a
`DRAFT` (already submitted, sent, …; `currentStatus` says what it is), `404` for an unknown id.

**Pressing submit again is always safe.** The answer is `200` the first time and `409` after that,
never a second case or a second delivery (two submits at the same moment are handled one after the
other). So if the submit request itself got no answer (network error, timeout), the page can offer
"try again": a `409` with `currentStatus` other than `DRAFT` means the first press did arrive.

There is no retry endpoint: `POST /api/cases/{id}/retry` was removed with the automatic retries and
answers `404` (Spring's default error body).

## `GET /api/cases/{id}/events`

The case's history, oldest first: one row when it was created and one for every status it got.

```json
[
  { "status": "DRAFT", "occurredAt": "2026-12-06T10:00:00.123456Z" },
  { "status": "SUBMITTED", "occurredAt": "2026-12-06T10:05:00.000001Z" },
  { "status": "DELIVERY_FAILED", "occurredAt": "2026-12-06T10:05:12.000412Z" },
  { "status": "SENT", "occurredAt": "2026-12-06T10:06:15.512000Z" }
]
```

`occurredAt` is an ISO-8601 instant in UTC, microsecond precision. `404` for an unknown id, `400`
for an id that is not a UUID.

## `POST /api/recipients/lookup`

Who a case with this category at this position would be sent to, **before** it is created, so the
page can show it next to "Skicka". Public and read-only, stores nothing, logs nothing. The position
is in the body, never in the URL.

```json
{ "latitude": 57.67463, "longitude": 12.35046, "category": "Gator och vägar" }
```

`latitude` and `longitude` follow the rules of a case; `category` is a Swedish category name (or
the enum name, like `STREETS`).

`200 OK`:

```json
{ "name": "Trafikverket", "roadOwner": "STATE", "roadNumber": "40" }
```

The same object as `recipient` in [the case object](#the-case-object). The case gets the same
recipient when it is created with the same position and category.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltig begäran` | A field is missing or invalid, or the body is not JSON. `fields` names the invalid fields, sorted (`category`, `latitude`, `longitude`). |
| 404 | `Ingen kommun på platsen` | No municipality covers the position. |

## `GET /api/me/cases`

The logged-in citizen's own cases, newest first: an array of [case objects](#the-case-object).
`401 Inte inloggad` without a login, `403 Åtkomst nekad` for staff. Cases reported anonymously,
even by the same person, are not in it until they are claimed (below).

## `POST /api/cases/{id}/claim`

Moves an anonymous case into the caller's account, in any status. Needs a logged-in **CITIZEN**
(session and CSRF token) **and** the case's key cookie (the browser that reported the case sends it
by itself). No body.

| Status | `title` | When |
|--------|---------|------|
| 200 | – | The account is now the owner. The body is the [case object](#the-case-object). The key is cleared in the database and the answer expires the `KF_CASE_KEY` cookie (`Max-Age=0`); from now on only the account opens the case. |
| 401 | `Inte inloggad` | Not logged in. |
| 403 | `Åtkomst nekad` / `Säkerhetstoken saknas` | Staff, or the CSRF token is missing. |
| 404 | `Ärendet finns inte` | Unknown id, wrong or missing key, or the case belongs to another account: all the same answer, so it never shows that a case exists. |
| 409 | `Ärendet finns redan på ditt konto` | The case is already in the caller's account (`reason`: `ALREADY_OWNED`). |

The key is compared in constant time (`CaseAccess`), the row is locked (two claims at once give one
owner), and neither the key nor an email address is logged.

## `GET /api/staff/cases/needs-attention`

STAFF only (`401` without a login, `403` for a citizen). Every `NEEDS_ATTENTION` case, oldest
first, with only what staff need to decide (no description, position or image):

```json
[
  {
    "id": "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c",
    "title": "Trasig gatlykta",
    "category": "Gatubelysning",
    "municipality": { "code": "1480", "name": "Göteborg" },
    "createdAt": "2026-12-06T10:00:00.123456Z",
    "attemptsStarted": 5,
    "lastEventAt": "2026-12-06T12:41:12.000412Z",
    "reason": "DELIVERY_GAVE_UP",
    "lastFailure": "ATTEMPTS_EXHAUSTED"
  }
]
```

`reason` is `DELIVERY_GAVE_UP` (every automatic attempt failed, or one failed permanently, for
example a rejected address) or `NO_MUNICIPALITY` (no
recipient; `municipality` is then `null`). `lastEventAt` is when the case last changed status.

`lastFailure` is why the last delivery failed, as a code (column `cases.last_failure`, migration
V11); the frontend shows it as "Senaste fel" in Swedish. `null` for a case that failed before V11.
It is always one of these codes, never an address, a name or a mail server's reply, and it is
cleared when the case is sent or sent again:

| `lastFailure` | Meaning | Text in Personal |
|---------------|---------|------------------|
| `RECIPIENT_REJECTED` | The recipient's mail server refused the address (permanent). | Mottagaren avvisade adressen. |
| `DELIVERY_REJECTED` | Another permanent refusal, e.g. of the message. | Mottagarens e-postserver avvisade meddelandet. |
| `IMAGE_MISSING` | The case's image is not in storage (permanent). | Bilden saknas i lagringen. |
| `ATTEMPTS_EXHAUSTED` | Every automatic attempt failed. | Alla automatiska försök misslyckades. |
| `NO_MUNICIPALITY` | No municipality, so no recipient. | Ingen kommun hittades för platsen. |
| `TEMPORARY_ERROR` | An attempt failed and another is booked (not seen in this list). | Tillfälligt fel hos mottagaren. |

## `POST /api/staff/cases/{id}/resend`

STAFF only, with the CSRF token. "Skicka igen": the case becomes `SUBMITTED`, due at once, with all
five automatic attempts again; the background delivery then sends it as any submitted case.
`200 OK` with [the case object](#the-case-object). `404` for an unknown id. `409 Otillåten
statusändring` with `currentStatus` if the case does not need attention (also after a second
click: pressing again is safe). `409 Ärendet kan inte skickas igen` with `"reason":
"NO_MUNICIPALITY"` for a case without a municipality.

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
  "createdAt": "2026-12-05T22:25:20.191077Z",
  "municipality": { "code": "1480", "name": "Göteborg" },
  "recipient": { "name": "Göteborg", "roadOwner": null, "roadNumber": null }
}
```

| Field | Type | Notes |
|-------|------|-------|
| `id` | string (UUID) | Generated by the backend. |
| `title`, `description` | string | As sent. |
| `category` | string | Swedish category name (always the exact name from the list above). |
| `latitude`, `longitude` | number | WGS84 decimal degrees. |
| `imageKey` | string (UUID) | Key of the image in private storage. |
| `status` | string | `DRAFT`, `SUBMITTED`, `DELIVERY_FAILED`, `SENT` or `NEEDS_ATTENTION` (see [status flow](#status-flow)). |
| `createdAt` | string | ISO-8601 instant in UTC, microsecond precision. |
| `municipality` | object | The municipality at the position: `code` (four-digit kommunkod) and `name`. Never its contact address. `null` only for a case created before migration V6 at a position in no municipality. |
| `recipient` | object | Who the case is sent to, so the page can say e.g. "Skickas till Trafikverket (väg 40)". `name`: `"Trafikverket"` or the municipality's name. `roadOwner`: `STATE`, `MUNICIPAL`, `PRIVATE`, or `null` if the case is not about a road, there is no road within 25 m or the owner is unknown. `roadNumber`: e.g. `"40"`, `"E6.20"`, `"27/40"`, or `null`. Never an address. `null` only when `municipality` is. See [the recipient](#the-recipient). |

## Errors

Errors are [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) problem details with
`Content-Type: application/problem+json`. `title` is Swedish (can be shown to users), `detail` is
English (for developers). Responses never echo what the client sent, and the backend never logs
field values: descriptions and positions can be personal data, and the reporter always is.
Problems of the email verification also have `reason`, a fixed English word a client can show
its own text by (`WRONG_CODE`, `CODE_EXPIRED`, `TOO_MANY_ATTEMPTS`, `TOO_MANY_CODE_MAILS`,
`CODE_MAIL_FAILED`, `EMAIL_NOT_VERIFIED`, `MISSING_REPORTER`).

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltigt ärende` | One or more fields are missing or invalid, or the position is in no Swedish municipality. `fields` names them. |
| 400 | `Ogiltig begäran` | The body is missing, is not JSON, or a value has the wrong JSON type (e.g. `"latitude": "abc"`). |
| 400 | `Ogiltigt id` | Any `/api/cases/{id}...` path with an id that is not a UUID. |
| 404 | `Ärendet finns inte` | Any `/api/cases/{id}...` path with an unknown id. |
| 400 | `Fel kod`, `Koden har gått ut` | [Confirm](#post-apicasesidverificationconfirm) with a wrong or expired code. |
| 403 | `E-postadressen är inte bekräftad` | Submit before the reporter's address is confirmed. |
| 409 | `Otillåten statusändring` | Submit, a code or confirm for a case that is not `DRAFT`. `currentStatus` says what it is. |
| 409 | `Ärendet saknar anmälare` | A code for a case from before reporters. |
| 429 | `För många kodmejl, vänta en stund`, `För många felaktiga försök` | See [sending a code](#post-apicasesidverification) and [confirm](#post-apicasesidverificationconfirm). |
| 503 | `Koden kunde inte skickas` | The code mail could not be sent. |
| 429 | `För många försök, vänta en stund` | More than 10 `POST /api/cases` a minute from one client. `Retry-After` gives the seconds to wait. Nothing is stored. ([security.md](security.md)) |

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
The possible names are `title`, `category`, `description`, `latitude`, `longitude`, `imageKey`,
`reporter` (missing altogether), `reporter.firstName`, `reporter.lastName`, `reporter.email`,
`reporter.phone` and `reporter.address`, and `code` for confirm.

An **unknown category** gives the same problem with `"fields": ["category"]`, but only once every
other field is valid (the category name is checked after the field rules). A missing or blank
`category` is reported together with the other fields.

### Position in no municipality

A valid position that no Swedish municipality covers (abroad, or the open sea outside the
territorial sea) gives the same problem with `"fields": ["latitude", "longitude"]`, checked once
every field rule passes. If the category is unknown too, all three are named:
`["category", "latitude", "longitude"]`.

**Suggested text for the frontend** (Swedish, can be shown as is):

| `fields` | Suggested text |
|----------|----------------|
| `["latitude", "longitude"]` from a valid position | Platsen ligger inte i någon svensk kommun. Välj en plats i Sverige eller i svenska kustvatten. |

The frontend cannot tell this apart from an out-of-range coordinate by `fields` alone, but its own
map or GPS never produces an out-of-range coordinate, so for a position it sent this text fits.
To check before the user fills in the form, ask `POST /api/municipalities/lookup` (404 means the
same thing).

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
  "title": "Ärendet kan inte skickas igen",
  "status": 409,
  "detail": "The case has no municipality to send it to.",
  "instance": "/api/staff/cases/870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c/resend",
  "reason": "NO_MUNICIPALITY"
}
```

`401 Inte inloggad`, `403 Åtkomst nekad` and `403 Säkerhetstoken saknas` come from the security
layer: [api-accounts.md](api-accounts.md#errors).

`instance` is the request path, except for `Ogiltigt id`, where the path is not a valid id and is
therefore not echoed (`/api/cases` instead). There is no `type` field, which in RFC 7807 means
`about:blank`: the `title` and `status` say everything.

Requests that Spring rejects before they reach the case API, such as a wrong `Content-Type`
(`415`) or a wrong HTTP method (`405`), get Spring Boot's default error body
(`{"timestamp", "status", "error", "path"}`), not a problem detail.

## Examples

Start the database and the backend first (README, "From the command line"). `curl` keeps the case
key in a cookie jar (`-c` saves, `-b` sends), as a browser does. The cookie is `Secure`; curl
sends it to `localhost` over plain HTTP, as browsers do.

```bash
# Create a case (201, Location header; the key goes into jar.txt)
curl -sS -i -c jar.txt -X POST http://localhost:8080/api/cases \
  -H 'Content-Type: application/json' \
  -d '{"title":"Trasig gatlykta","category":"Gatubelysning",
       "description":"Lyktan vid gångvägen lyser inte.",
       "latitude":57.7066,"longitude":11.9668,
       "imageKey":"00000000-0000-4000-8000-000000000001",
       "reporter":{"firstName":"Anna","lastName":"Andersson",
                   "email":"anna.andersson@example.se"}}'

# Read it back (use the id from the Location header)
curl -sS -b jar.txt http://localhost:8080/api/cases/<id>

# Without the key it is 404, as for an unknown id
curl -sS http://localhost:8080/api/cases/<id>

# Submit without a confirmed address: 403 "E-postadressen är inte bekräftad"
curl -sS -b jar.txt -X POST http://localhost:8080/api/cases/<id>/submit

# Mail a code (202). With NOTIFICATION_SENDER=email it is in MailDev: http://localhost:1080
curl -sS -i -X POST http://localhost:8080/api/cases/<id>/verification

# Confirm it (200, "status": "SUBMITTED"); within 30 seconds the background job sends the case
curl -sS -X POST http://localhost:8080/api/cases/<id>/verification/confirm \
  -H 'Content-Type: application/json' -d '{"code":"<the six digits>"}'

# Read it again: "status": "SENT"
curl -sS -b jar.txt http://localhost:8080/api/cases/<id>

# Its history
curl -sS -b jar.txt http://localhost:8080/api/cases/<id>/events

# Submitting or confirming again is 409 "Otillåten statusändring"
curl -sS -b jar.txt -X POST http://localhost:8080/api/cases/<id>/submit

# To see DELIVERY_FAILED and the automatic retries, start the backend with
# NOTIFICATION_SIMULATE_FAILURE=true and read the case and its history now and then; after the
# fifth failed attempt (about 2 h 36 min) it is NEEDS_ATTENTION. Staff then see it in
# GET /api/staff/cases/needs-attention and send it again (login: api-accounts.md).

# 400 with the invalid fields
curl -sS -X POST http://localhost:8080/api/cases \
  -H 'Content-Type: application/json' -d '{"title":"","latitude":91}'
```

## Storage

Table `cases` (`backend/src/main/resources/db/migration/V1__create_cases.sql`): all columns are
`NOT NULL`; `category` and `status` hold the enum names (`STREET_LIGHTING`, `DRAFT`), not the
Swedish names; the database also checks the latitude/longitude ranges and the status values.
The position is two plain `double precision` columns for now; a PostGIS geometry comes later.
V4 (`V4__background_delivery.sql`) added `attempts_started` (delivery attempts begun) and
`next_attempt_at` (when the next attempt is due; empty when the case is not waiting for delivery,
which the database checks) and the status `NEEDS_ATTENTION` in both tables. Cases that existed
before V4 got their attempts counted from the history, and those still waiting became due.

Table `case_events` (`V2__create_case_events.sql`): one row per history entry (`case_id`,
`status`, `occurred_at`), only ever inserted. `case_id` references `cases` with `ON DELETE
CASCADE`, so deleting a case also deletes its history. The database checks the status values.
V2 gave every case that existed before it a `DRAFT` row at its `created_at`.

V6 (`V6__case_municipality.sql`) added `municipality_code`: the case's municipality, a foreign
key to `municipalities` with an index. It may be empty only for a case created before V6:
those got the municipality at their position, and one at a position in no municipality kept none.
Such a case cannot be delivered: the background job moves it to `NEEDS_ATTENTION`
([case-lifecycle.md](case-lifecycle.md)).

V10 (`V10__case_owner_and_key.sql`) added `owner_id` (the owning account, a foreign key to `users`
with an index) and `key_hash` (the SHA-256 of the case key, 32 bytes). The database allows at most
one of them on a case. Cases from before V10 have neither. An index on `NEEDS_ATTENTION` cases serves
the staff list.

V8 (`V8__road_owners.sql`) added `road_owner` (`STATE`, `MUNICIPAL` or `PRIVATE`, checked by the
database) and `road_number`: the road at the position, for a road category, found when the case
was created; both empty otherwise, and for every case created before V8. V8 also added the table
`road_segments` ([api-road-owners.md](api-road-owners.md#storage)).

V7 (`V7__reporter_and_email_verification.sql`) added the reporter: `reporter_first_name`,
`reporter_last_name`, `reporter_email`, `reporter_phone`, `reporter_address` and
`reporter_verified_at` (when the address was confirmed). They are empty only for a case created
before V7. The database keeps a reporter whole: first name, last name and email all set or all
empty, and no phone, address or confirmation without them. V7 also added the table
`email_verification` (one row per code mail: the address, the code's hash, when it was sent and
expires, failed attempts and when it was used), owned by `se.kommunfix.verification`
([security.md](security.md#email-verification)).

## Sending: simulated or email to a test mailbox

Each case is addressed to its municipality's contact address from the registry; today every one is
a placeholder (`kommun-1480@kommunfix.example`), and the database refuses real addresses
([api-municipalities.md](api-municipalities.md#storage)). A road case on a state road is addressed to
Trafikverket's placeholder `trafikverket@kommunfix.example` instead
([api-road-owners.md](api-road-owners.md)); its email also names the road and its owner. `NOTIFICATION_SENDER` chooses the sender:

| Property | Environment variable | Default |
|----------|---------------------|---------|
| `kommunfix.notification.sender` | `NOTIFICATION_SENDER` | `simulated` (tests always use it); `.env.example` and docker compose set `email` |

**Email** (`EmailCaseSender`): a plain-text email with the stored JPEG attached goes to the MailDev
test mailbox (`docker compose up -d`, then read it at <http://localhost:1080>). MailDev never
relays, and the sender refuses any address outside `kommunfix.example`. Same `Message-ID`
(`<case-<id>@kommunfix.example>`) on every attempt. An SMTP 5xx reply to the recipient or the
message, or a missing image, is a permanent error: the case goes straight to `NEEDS_ATTENTION`
([case-lifecycle.md](case-lifecycle.md)).

| Property | Environment variable | Default |
|----------|---------------------|---------|
| `kommunfix.notification.email.host` | `MAIL_HOST` | `localhost` (`maildev` in docker compose) |
| `kommunfix.notification.email.port` | `MAIL_PORT` | `1025` (MailDev) |
| `kommunfix.notification.email.from` | | `noreply@kommunfix.example` (must be under `kommunfix.example`) |
| `kommunfix.notification.email.connect-timeout` / `read-timeout` / `write-timeout` | | `5s` each |
| `kommunfix.notification.email.send-deadline` | | `60s`: a whole send; must be at least connect + read timeout |

**Simulated** (`SimulatedCaseSender`): "delivers" a case by writing one log line with the case id
only, never the case content or the address:

```
Case 870fd6b4-… delivered (simulated, nothing was sent)
```

| Property | Environment variable | Default |
|----------|---------------------|---------|
| `kommunfix.notification.simulated.fail-deliveries` | `NOTIFICATION_SIMULATE_FAILURE` | `false`; `true` makes every delivery fail, to try `DELIVERY_FAILED`, the automatic retries and `NEEDS_ATTENTION` |

The earlier setting `NOTIFICATION_RECIPIENT` no longer exists.

**The reporter in the email.** After the position, the municipality's email has an "Anmälare"
section: name, the email address (marked as confirmed), and phone and address when given:

```
Anmälare:
Namn: Anna Andersson
E-post: anna.andersson@example.se (bekräftad)
Telefon: 070-123 45 67
Adress: Storgatan 1, 411 01 Göteborg
```

**Code mails** go the same way: with `NOTIFICATION_SENDER=email` to the same SMTP server
(MailDev), with `simulated` nowhere. They go to the reporter's own address, which is why it must be
MailDev locally: MailDev keeps every mail and relays none. `kommunfix.verification.mail.*` takes
its values from the settings above.

## Background jobs

| Property | Environment variable | Default |
|----------|---------------------|---------|
| `kommunfix.jobs.enabled` | `KOMMUNFIX_JOBS_ENABLED` | `true`; `false` stops delivery and draft clean-up (a kill switch) |
| `kommunfix.delivery.pauses` | | `1m,5m,30m,2h`: the pause before each retry; N pauses give N + 1 attempts |
| `kommunfix.delivery.lease` | | `10m`: how long a case is held while one attempt runs; must be far above the sender's timeout |
| `kommunfix.delivery.batch-size` | | `20` cases per run |
| `kommunfix.delivery.poll-interval` | | `30s` |
| `kommunfix.cleanup.draft-max-age` | | `24h`: a draft not submitted in this time is deleted with its image |
| `kommunfix.cleanup.interval` | | `1h` |
| `kommunfix.cleanup.batch-size` | | `100` drafts per run |

How a case is sent once even with two backend instances, and why delivery is *at least once*:
[case-lifecycle.md](case-lifecycle.md).

## Limitations

- Delivery is at least once: if the backend stops after a delivery but before it is recorded, the
  case is sent again when its 10-minute lease ends ([case-lifecycle.md](case-lifecycle.md)).
- A `NEEDS_ATTENTION` case without a municipality cannot be moved on: "send again" refuses it and
  choosing a municipality is not built.
- A case reported anonymously cannot be moved into an account later, and a lost key is a lost
  case (security.md §6).
- The `imageKey` of a new case is checked only for its format, not that the reporter uploaded it
  (security.md §3).
- Code mails need `NOTIFICATION_SENDER=email` (MailDev). With `simulated` no mail is sent, so no
  one can submit.
