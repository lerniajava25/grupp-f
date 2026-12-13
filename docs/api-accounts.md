# Accounts API

Author: Lenson Gonzalez (@lenzxn)

Accounts are **optional**: reporting works without one, through the case key
([api-cases.md](api-cases.md#who-may-open-a-case)). An account lets a citizen see their cases on any
device, and lets staff see and send again the cases that need attention. Security design and
threats: [security.md](security.md). What the frontend builds: [frontend-login.md](frontend-login.md).

Implementation: `se.kommunfix.user` (`AuthController`, `MeController` → `AccountService` →
`AccountRepository`; `SecurityConfiguration` for who may call what), table `users`
(`V9__create_users.sql`). Spring Security, bcrypt (cost 12), sessions in the backend's memory.

## Roles

| Role | How it is created | May |
|------|-------------------|-----|
| `CITIZEN` | `POST /api/auth/register` | own the cases it reports, `GET /api/me/cases` |
| `STAFF` | **only at startup**, from `KOMMUNFIX_STAFF_EMAIL` and `KOMMUNFIX_STAFF_PASSWORD` ([README](../README.md)) | `/api/staff/**` ([api-cases.md](api-cases.md)) |

There is no way to create staff or change a role through the API.

## The session cookie

After login or registration the response sets `KF_SESSION`: `HttpOnly`, `SameSite=Strict`,
`Secure`, `Path=/`, no `Max-Age` (gone when the browser closes). A session ends after 30 minutes
without a request. A restart of the backend ends every session. The frontend never reads the
cookie and never stores anything about the login itself; the browser sends it.

`Secure` is on by default. Chrome and Firefox accept it on `http://localhost`; if a browser does
not, start the backend with `KOMMUNFIX_COOKIE_SECURE=false` (local development only).

## CSRF token

Every request that is not `GET`, `HEAD`, `OPTIONS` or `TRACE` needs the CSRF token **if** it goes to
`/api/auth/**` or carries `KF_SESSION`. Anonymous requests to the case, image and municipality
endpoints do not.

1. `GET /api/auth/csrf` → `204` and the cookie `XSRF-TOKEN` (readable by scripts on purpose,
   `SameSite=Strict`, `Secure`, `Path=/`).
2. On every unsafe request, send that cookie's **current** value as the header `X-XSRF-TOKEN`.
3. The token changes at login, registration and logout (the response sets the new cookie), so read
   the cookie each time; never keep it in a variable.

Without the header the answer is `403 Säkerhetstoken saknas`.

## `GET /api/auth/csrf`

`204 No Content`, sets `XSRF-TOKEN`. Anyone.

## `POST /api/auth/register`

Anyone, CSRF token, `Content-Type: application/json` (anything else is `415`).

```json
{ "email": "anna@example.se", "password": "korrekt häst batteri" }
```

| Field | Rule |
|-------|------|
| `email` | required, an email address, at most 254 characters. Stored lower-case and trimmed, so `Anna@Example.se` and `anna@example.se` are one account. |
| `password` | required, 12–64 characters and at most 72 bytes in UTF-8. No other rules (spaces and any letters are fine). |

There is no `role` field: registration always creates a CITIZEN.

- `201 Created`, `Location: /api/me`, body `{"email": "anna@example.se", "role": "CITIZEN"}`. The
  new account is **logged in** (new session, new CSRF token).
- `400 Ogiltigt konto` with `fields` (sorted names of the invalid fields).
- `409 E-postadressen används redan`.

## `POST /api/auth/login`

Anyone, CSRF token, JSON.

```json
{ "email": "anna@example.se", "password": "korrekt häst batteri" }
```

- `200 OK`, body `{"email": "anna@example.se", "role": "CITIZEN"}`, a **new** session id (an old
  one stops working) and a new CSRF token.
- `401 Inloggningen misslyckades` for a wrong password, an unknown email **and** a locked account:
  the same answer, so it never shows whether an email has an account.

**Lockout:** five failed logins in a row lock the account for 15 minutes. During the lock even the
right password gets `401`. A successful login resets the count. (Settings
`kommunfix.login.max-failures`, `kommunfix.login.lock-duration`.)

## `POST /api/auth/logout`

Anyone, CSRF token. `204 No Content`; the session ends and `KF_SESSION` is deleted. Also `204` when
not logged in.

## `GET /api/me`

`200 OK` with `{"email", "role"}` when logged in, `401 Inte inloggad` otherwise. The frontend calls it
at start to know who is logged in.

## Errors

All are `application/problem+json`, Swedish `title`, English `detail`, never an echoed email or
password.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltigt konto` | invalid registration or login fields (`fields`) |
| 400 | `Ogiltig begäran` | the body is not the documented JSON, or the URL is malformed (refused before any endpoint) |
| 401 | `Inloggningen misslyckades` | login refused |
| 401 | `Inte inloggad` | an endpoint that needs a login, without one |
| 403 | `Åtkomst nekad` | logged in, but the role may not do this (or the path does not exist) |
| 403 | `Säkerhetstoken saknas` | the CSRF token is missing or wrong |
| 409 | `E-postadressen används redan` | registration with a taken email |

## Examples

```bash
J=jar.txt
# The CSRF cookie, then its value
curl -sS -c $J http://localhost:8080/api/auth/csrf
T=$(awk '$6=="XSRF-TOKEN"{print $7}' $J)

# Register (201, logged in; the response sets a new token, read it again)
curl -sS -b $J -c $J -H "X-XSRF-TOKEN: $T" -H 'Content-Type: application/json' \
  -d '{"email":"anna@example.se","password":"korrekt häst batteri"}' \
  http://localhost:8080/api/auth/register
T=$(awk '$6=="XSRF-TOKEN"{print $7}' $J)

# Who am I, my cases
curl -sS -b $J http://localhost:8080/api/me
curl -sS -b $J http://localhost:8080/api/me/cases

# Log out
curl -sS -b $J -c $J -X POST -H "X-XSRF-TOKEN: $T" http://localhost:8080/api/auth/logout
```

## Storage

Table `users` (`V9__create_users.sql`): `id`, `email` (unique, lower-case, checked by the
database), `password_hash` (`{bcrypt}…`), `role` (`CITIZEN` or `STAFF`), `failed_logins`,
`locked_until`, `created_at`. Cases point to their owner with `cases.owner_id` (V10).

## Limitations

No password change or reset, no email verification, no account deletion, one staff account, and an
anonymous case cannot be moved into an account (security.md §3).
