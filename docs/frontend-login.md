# Login in the frontend: what to build

Author: Lenson Gonzalez (@lenzxn), for the frontend owner (@Dusknery)
Purpose: what the frontend needs for accounts, "my cases" and the staff list. The backend is done;
the API is in [api-accounts.md](api-accounts.md) and [api-cases.md](api-cases.md). Nothing in
`frontend/` is changed by the backend work: these are suggestions for your code.

## 1. Same origin, cookies are automatic

- **Vite dev proxy**, so the page and `/api` are one origin (`vite.config.ts`):
  `server: { proxy: { '/api': 'http://localhost:8080' } }`. In production, serve the frontend and
  `/api` from one origin too. The backend has no CORS configuration on purpose (adding one is a
  security change).
- Call the API with plain `fetch('/api/…')`. Same-origin credentials are the default, so the
  browser sends `KF_SESSION` (login) and `KF_CASE_KEY` (anonymous cases) by itself.
- **Never** put a password, session or key in `localStorage` or `sessionStorage`. The cookies are
  `HttpOnly`: scripts cannot read them, and do not need to. Case **ids** may be kept in
  `localStorage` (for example "my reports on this device"): an id alone opens nothing.

## 2. CSRF: one helper for every POST

1. At app start: `await fetch('/api/auth/csrf')` (sets the `XSRF-TOKEN` cookie).
2. Every `POST` reads the cookie **at that moment** and sends it as `X-XSRF-TOKEN`:

```ts
function csrfToken(): string {
  return document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '';
}

export function apiPost(path: string, body?: unknown): Promise<Response> {
  return fetch(path, {
    method: 'POST',
    headers: {
      'X-XSRF-TOKEN': csrfToken(),
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}
```

The token changes at login, registration and logout, so never cache it. A `403` titled
"Säkerhetstoken saknas" means the header was missing or old.

## 3. Login state

At start, `GET /api/me`: `200 {email, role}` means logged in, `401` means anonymous. A "Logga ut"
button sends `apiPost('/api/auth/logout')` (`204`); then treat the user as anonymous. After 30
minutes without requests the session ends: any `401 Inte inloggad` means "show the login page".

## 4. Pages

| Page | Calls | Answers to handle |
|------|-------|-------------------|
| **Registrera** (email, password 12–64 characters; a repeat field is only in the browser) | `apiPost('/api/auth/register', {email, password})` | `201`: logged in, go to "Mina ärenden". `400`: `fields` names the bad fields. `409`: "E-postadressen används redan". |
| **Logga in** | `apiPost('/api/auth/login', {email, password})` | `200`: `role` `STAFF` → the staff list, `CITIZEN` → "Mina ärenden". `401`: one message only, "Fel e-post eller lösenord. Efter 5 misslyckade försök låses kontot i 15 minuter." Never say which was wrong. |
| **Flytta gästens ärende till kontot** (from the receipt's "Skapa konto" / "Logga in") | after the login: `POST /api/cases/{id}/claim`, no body | `200`: go to "Mina ärenden" with "Ärendet har lagts till på ditt konto." Anything else: still logged in, show that the case could not be added. Keep only the case id while logging in (sessionStorage), never the key. |
| **Mina ärenden** (CITIZEN) | `GET /api/me/cases` | An array of cases, newest first (same shape as `GET /api/cases/{id}`). A case opens with `GET /api/cases/{id}` and `/events`. |
| **Ärenden som behöver åtgärd** (STAFF) | `GET /api/staff/cases/needs-attention` | Table: title, category, municipality (or "Saknar kommun"), created, attempts, reason. |
| "Skicka igen" button in that table | `apiPost('/api/staff/cases/{id}/resend')` | `200`: remove the row. `409`: show why (`reason: NO_MUNICIPALITY`, or `currentStatus` if someone already sent it). `401`: login page. `403`: not staff. |

Status texts for the reporter: `DRAFT` "Utkast"; `SUBMITTED` and `DELIVERY_FAILED` "Mottaget";
`SENT` "Skickat till kommunen"; `NEEDS_ATTENTION` "Mottaget – vi tittar på det".

Hiding the staff menu from citizens is a convenience, not security (security.md P1): the backend
refuses anyway.

## 5. The anonymous flow does not change

`POST /api/cases` and `POST /api/cases/{id}/submit` work as before without a login (and without the
CSRF header, though sending it does no harm). After creating, the browser holds the case key, so
the case opens **in this browser** for 30 days. Tell the user once, for example "Ärendet kan bara
öppnas i den här webbläsaren. Logga in innan du rapporterar för att se dina ärenden på alla
enheter." A logged-in citizen's new cases belong to the account instead.

When logged in, every `POST` (also `/api/cases`, `/api/images/analyze`,
`/api/municipalities/lookup`) needs the CSRF header: use `apiPost` everywhere.

## 6. Errors

All errors are `application/problem+json` with a Swedish `title` you can show:
[api-accounts.md](api-accounts.md#errors), [api-cases.md](api-cases.md#errors).
