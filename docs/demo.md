# Demo

The branch `demo` is what we present on 2026-12-18. It has a mobile-first UI in `frontend/` and the
backend changes made for the demo. The user takes or chooses a photo and gets a filled-in report
that can be edited. Anyone can report without an account: the user fills in their name and email
(phone and address optional). "Skicka" creates the case, mails a six-digit code to that address, and the case is
submitted once the user types the code in (`POST /api/cases`, `POST /api/cases/{id}/verification`,
then `POST /api/cases/{id}/verification/confirm`, [api-cases.md](api-cases.md)). The code mail is
in MailDev too, so it needs `NOTIFICATION_SENDER=email` (the default in `.env`). The receipt shows the case
number, the municipality and the status, read every 5 seconds until it is `SENT` or
`NEEDS_ATTENTION`. The case goes by email to the MailDev test mailbox (<http://localhost:1080>),
never to a real municipality. "När" is not sent: the case API has no such field.

Login ([api-accounts.md](api-accounts.md)): "Logga in" is one page for everyone; after login
`GET /api/me` decides where the user lands, a citizen in **Mina ärenden** (`/mina-arenden`, their own
cases) and staff in **Personal** (`/personal`, the cases that need attention, with "Skicka igen"
after a confirmation). "Skapa konto" makes a citizen account. A logged-in citizen still gets the
email code before the case is submitted: accounts have no email verification. A guest's case is
opened by the case key cookie of the browser that created it ([api-cases.md](api-cases.md#who-may-open-a-case)).
A guest can move that case into an account afterwards: the receipt offers "Skapa konto" and "Har du
redan konto? Logga in"; after either, the case is claimed (`POST /api/cases/{id}/claim`) and shows in
Mina ärenden with "Ärendet har lagts till på ditt konto." Only the case id is carried through the
login (sessionStorage), never the key. The report form tells a logged-out user "Logga in först, så
sparas ärendet på ditt konto."
The staff account comes from `KOMMUNFIX_STAFF_EMAIL` and `KOMMUNFIX_STAFF_PASSWORD` in `.env`.

## Demo cases for Personal

Personal lists the cases that need attention, each with "Senaste fel": why the last delivery
failed. To have something to show, set this in `.env` and start again:

```bash
KOMMUNFIX_DEMO_CASES=true
docker compose --profile app up -d
```

At startup the backend then creates four made-up cases that need attention, once (a restart creates
nothing new, also after a case has been sent again):

| Case | Municipality | Senaste fel | "Skicka igen" |
|------|--------------|-------------|---------------|
| Potthål i körbanan på Storgatan | Göteborg | Mottagaren avvisade adressen. | sent to MailDev |
| Trasig gatlykta vid Möllevångstorget | Malmö | Alla automatiska försök misslyckades. | sent to MailDev |
| Nedfallet träd över cykelbanan | Uppsala | Bilden saknas i lagringen. | comes back: the image is still missing |
| Översvämmad gångväg vid hamnen | none | Ingen kommun hittades för platsen. | refused: "Ärendet saknar kommun och kan inte skickas." |

The reporters are `demo-1@kommunfix.example` … `demo-4@kommunfix.example` (the reserved test domain).
The default is `false`, and the cases are not a migration: with the flag off nothing is created. To
get the four cases back after sending them, delete the demo cases (or reset the database volume,
below) and start again. Never turn it on outside a demo.

## Run or switch version

The deployed version is whatever branch is checked out:

```bash
git checkout demo    # or main
git pull
docker compose --profile app up -d --build
```

Open <http://localhost:8081>. On a phone, use the tunnel's HTTPS address: browsers only share the
position over HTTPS (or on `localhost`).

## Branch rules until the presentation (2026-12-18)

The same rules as at the top of [AGENTS.md](../AGENTS.md):

- **All work goes to `demo`, frontend and backend.** Branch from `demo` and open every pull request
  against `demo`.
- **`main` is frozen.** It gets no new pull requests until after the presentation.
- **Never merge `main` into `demo`, or `demo` into `main`.** What to bring over to `main`, and how, is
  decided after the presentation.
- **Migrations are allowed on `demo`.** `demo` has `V7__reporter_and_email_verification.sql`, which
  `main` does not have, `V8__road_owners.sql`, and login's `V9__create_users.sql` and
  `V10__case_owner_and_key.sql`, and `V11__case_last_failure.sql`; the next free number is `V12`.
- **To run `main` again, reset the database volume.** `main` and `demo` use the same local database.
  After `demo` has run, its schema has V7, and Flyway on `main` refuses to start (a migration it
  does not know). Reset the database, which deletes every local case:

  ```bash
  git checkout main
  docker compose --profile app down
  docker volume ls | grep db-data   # the database volume, e.g. grupp-f_db-data
  docker volume rm <the database volume>
  docker compose --profile app up -d --build
  ```

  Going back to `demo` needs no reset: Flyway applies V7 on top of `main`'s schema.

## Good to know

- AI suggestions need `GOOGLE_API_KEY` in `.env`. Without it the fields get a fixed placeholder text.
- The free Gemini tier may use what is sent: no people, faces or licence plates in the photos.
- The photo is stored when it is analysed, also if the report is never sent.
- "Ta foto" asks for the phone's position. "Välj bild" does not, because the photo may be old.
