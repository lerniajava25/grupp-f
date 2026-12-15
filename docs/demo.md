# Demo

The branch `demo` is what we present on 2026-12-18. It has a mobile-first UI in `frontend/` and the
backend changes made for the demo. The user takes or chooses a photo and gets a filled-in report
that can be edited. There is no login. "Skicka" creates the case and approves it (`POST /api/cases`,
then `POST /api/cases/{id}/submit`, [api-cases.md](api-cases.md)). The receipt shows the case
number, the municipality and the status, read every 5 seconds until it is `SENT` or
`NEEDS_ATTENTION`. The case goes by email to the MailDev test mailbox (<http://localhost:1080>),
never to a real municipality. "När" is not sent: the case API has no such field.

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
- **Never add a Flyway migration that `main` does not have.** `main` and `demo` use the same local
  database. With a migration that `main` does not have, the backend on `main` no longer starts.

## Good to know

- AI suggestions need `GOOGLE_API_KEY` in `.env`. Without it the fields get a fixed placeholder text.
- The free Gemini tier may use what is sent: no people, faces or licence plates in the photos.
- The photo is stored when it is analysed, also if the report is never sent.
- "Ta foto" asks for the phone's position. "Välj bild" does not, because the photo may be old.
