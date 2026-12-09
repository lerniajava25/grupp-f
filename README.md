# KommunFix

> **Status:** early development. The backend exposes `GET /api/health`, `POST /api/images/analyze`
> ([docs/api-images.md](docs/api-images.md)) and the case API: create, read, approve and history
> under `/api/cases`, with delivery to a simulated recipient in the background (automatic retries)
> ([docs/api-cases.md](docs/api-cases.md)), and `POST /api/municipalities/lookup`
> ([docs/api-municipalities.md](docs/api-municipalities.md)). The registry holds Sweden's 290
> municipalities with Lantmäteriet's borders; every new case gets the municipality at its position
> and is addressed to it (placeholder addresses only, so nothing reaches a real municipality).

## The idea

KommunFix is a **national web app** where citizens report problems in public spaces, such as
potholes, broken streetlights or fallen trees, simply by **taking a photo**.

The app does the heavy lifting. It reads the image's location, lets AI suggest a title, description
and category, works out **which municipality** is responsible from official boundaries, and sends
the case to the right recipient. Citizens don't need to know which municipality or department to
contact, and municipalities receive structured, well-described reports.

## User flow

1. **Photograph** the problem (or upload an existing photo).
2. The image is **stored privately in Garage (S3)**.
3. **EXIF/GPS metadata** is extracted from the image (location, time).
4. **Spring AI** analyses the image and **suggests a title, description and category**.
5. The user **confirms or adjusts the position on a map** (required if the image has no GPS data).
6. **PostGIS** looks up the **responsible municipality** from municipality boundaries.
7. The user **reviews and approves** the case (and can edit the AI suggestions).
8. The case is **sent by email** to the municipality (or to a **simulated recipient** in dev/MVP).
9. The case is **saved with a history** of status changes and events.

## Architecture

A Spring Boot backend organised into clearly separated services (packages under `se.kommunfix`),
a React + Vite + TypeScript frontend, PostGIS for data and geography, and Garage for images.

```
 Browser ──▶ frontend/ (React + Vite) ──/api/...──▶ backend/ (Spring Boot, se.kommunfix)

 Backend services and what they talk to:

   User ──────────┐
   Case ──────────┤
   Geo ───────────┼──▶ PostgreSQL + PostGIS  (users, cases, history, boundaries)
   Municipality ──┘
   Storage ───────────▶ Garage S3            (private images)
   Metadata ──────────▶ EXIF/GPS from the uploaded image
   AI ────────────────▶ Spring AI ──▶ Gemini (Google GenAI, free tier)
   Notification ──────▶ Email / simulated recipient
```

| Service | Responsibility |
|---------|----------------|
| **User** | Citizen identity/session, consent, own cases. Minimal personal data. |
| **Case** | Core domain: creating, approving and storing cases, statuses and history. |
| **Storage** | Upload/download of images to/from Garage. Private bucket, presigned URLs. |
| **AI** | Image analysis via Spring AI → suggested title, description, category. Gemini behind a provider-neutral interface. |
| **Geo** | Coordinates, map position validation, spatial queries in PostGIS. |
| **Municipality** | Municipality boundaries and contact details; "which municipality owns this point?". |
| **Metadata** | Extracts EXIF/GPS from images and strips sensitive metadata before storage/sharing. |
| **Notification** | Sends the approved case by email, or to a simulated recipient. |

More detail, including the development rules, is in [AGENTS.md](AGENTS.md).

## Tech stack

| Area | Choice |
|------|--------|
| Backend | Java 25, Spring Boot 4.2, Maven (wrapper) |
| Database | PostgreSQL + PostGIS |
| Image storage | Garage (S3-compatible) |
| AI | Spring AI 2.1 + Google GenAI (Gemini Flash, free tier); a fake analyzer without a key |
| Frontend | React + Vite + TypeScript, Leaflet maps; tests with Vitest + Testing Library |
| CI/CD | GitHub Actions |
| Local dev | Docker Compose |

## Team roles

| Role | Focus |
|------|-------|
| **Backend / business logic** | Case, User, Municipality and Notification services, API design, database, municipality boundary data |
| **Frontend / GeoData** | Frontend stack and UI, map and position confirmation, Geo |
| **AI / integration / CI/CD** | AI and Metadata services, Garage/Storage integration, CI/CD pipeline, Docker |

## MVP vs later

**MVP**

- Upload a photo → stored privately in Garage
- EXIF/GPS extraction, with manual map positioning as fallback
- AI suggestions for title, description and category, editable by the user
- Municipality lookup from boundaries in PostGIS
- User approves → case sent to a **simulated recipient** (or a test mailbox)
- Case saved with status history

**Later**

- Real email/API delivery to municipalities, per-municipality routing
- Logged-in "my cases" with status updates
- Municipality-side view to receive and update cases
- Duplicate detection (same problem reported nearby)
- Multiple images per case, accessibility improvements, multiple languages

## Known limitations

- **Placeholder municipality addresses:** every municipality has a `kommun-<code>@kommunfix.example`
  address, and the database refuses real ones until an approved migration allows them.
- **Municipality integration:** municipalities have no common intake API. Email (or a simulated
  recipient) is used for now, and contact details must be maintained manually.
- **Missing GPS:** many images lack location data (stripped by the phone, app or screenshot). The user
  must then set the position manually on the map.
- **AI misreads:** the AI can suggest the wrong category or description. Suggestions are only
  suggestions, and the user always reviews and approves before sending.
- **GDPR:** images can contain faces, licence plates and homes, and the GPS position can reveal where
  someone lives. Images are private by default, metadata is minimised and personal data is never
  logged. The free Gemini tier may use what is sent to improve Google's products, see
  [AI analysis with Gemini](#ai-analysis-with-gemini-gdpr) and [AGENTS.md](AGENTS.md#4-security--privacy).

## Testa själv

Try the image analysis locally, without a frontend. You need Docker and JDK 25 (IntelliJ optional).

1. **Clone and create your `.env`** (random secrets, nothing to fill in):
   ```bash
   git clone https://github.com/lerniajava25/grupp-f.git && cd grupp-f
   ./scripts/init-env.sh
   ```
   For real AI suggestions, put your own free Gemini key in `.env`: `GOOGLE_API_KEY=...`
   ([how to get one](#ai-analysis-with-gemini-gdpr)). Without a key you get a fixed placeholder
   suggestion.
2. **Start the services:** `docker compose up -d`. This starts PostGIS and Garage, and
   `garage-init` creates the bucket and the backend's S3 key from `.env` automatically.
3. **Start the backend:** in IntelliJ, pick the **Backend** run configuration and press Run. It
   loads `.env` itself. Or run everything in Docker instead:
   `docker compose --profile app up -d --build`. The startup log says which AI is active:
   `AI analysis: Gemini (model …)` or `AI analysis: FAKE analyzer …`, and whether HEIC (iPhone)
   photos can be decoded: `AI image copy: … HEIC: yes (libheif)`. For HEIC outside Docker, install
   libheif once, see [HEIC support](#heic-support-iphone-photos).
4. **Open Swagger UI** at <http://localhost:8080/swagger-ui.html> → **POST /api/images/analyze** →
   **Try it out** → choose an image → **Execute**. The response shows the metadata (GPS, time) and
   the AI `suggestion`.

Use only test images **without people, faces or licence plates** (the free Gemini tier may use what
is sent, see [GDPR](#ai-analysis-with-gemini-gdpr)).

**curl instead of Swagger:**

```bash
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@path/to/test-image.jpg;type=image/jpeg"
```

**If something doesn't work:**

- *Port already in use* (e.g. another Postgres on 5432): change `POSTGRES_PORT`, `GARAGE_S3_PORT`
  or `BACKEND_PORT` in `.env`. If you change `GARAGE_S3_PORT`, also change `S3_ENDPOINT` for
  IntelliJ.
- *Upload fails with a storage error:* check `docker compose logs garage-init` (it should end with
  `Done.`).
- *`suggestion` is `null`:* Gemini failed, timed out or the free quota is used up (HTTP 429), or the
  image could not be decoded (e.g. HEIC without libheif). The backend log says why: for Gemini the
  root cause, the HTTP status and Google's error code and message.
- *Start over:* `docker compose down -v` wipes all local data. The next `up` sets everything up again.

## Quick start

**Prerequisites:** IntelliJ IDEA (Community or Ultimate), JDK 25, Docker with Docker Compose v2.
The build checks this: on an older JDK it stops immediately with "Java 25 krävs, du har …".
Maven comes via the wrapper (`./mvnw`), so there is nothing else to install.

### Open in IntelliJ

1. **File → New → Project from Version Control…** (or **Get from VCS** on the welcome screen),
   paste the repository URL and clone.
2. IntelliJ detects the root `pom.xml` and imports the Maven project automatically
   (if asked, choose **Trust Project** / **Load Maven Project**).
3. Pick **JDK 25**: **File → Project Structure → Project → SDK** (use *Download JDK…* if you
   don't have one, e.g. Eclipse Temurin 25).
4. In the run configuration dropdown (top right), choose **Backend** and press Run.
   Open <http://localhost:8080/api/health> → `{"status":"ok"}`.
   The backend needs the running database: create `.env` and start the services first (see
   [Local services](#local-services-database-and-image-storage)). The **Backend** configuration
   loads `.env` itself, including the `POSTGRES_*` values.
5. Run **All tests** to run the whole test suite with Maven.

The shared run configurations live in `.run/` and are committed; the rest of `.idea/` is ignored.

### Local services (database and image storage)

```bash
# 1. Create .env with random secrets (only empty values are filled; safe to run again)
./scripts/init-env.sh

# 2. Start PostGIS + Garage. garage-init sets up the layout, the bucket and the backend's S3 key
#    from .env on first start (no manual steps).
docker compose up -d

# Optional: also run the backend in Docker (port BACKEND_PORT, default 8080)
docker compose --profile app up -d --build
```

The IntelliJ **Backend** run configuration loads `.env` from the repository root
(`-Dspring.config.import=optional:file:../.env[.properties]`), including `GOOGLE_API_KEY` and
`GEMINI_MODEL`. Environment variables still win over `.env`. Values in `.env` must not be quoted.

Stop services with `docker compose down` (add `-v` to wipe all local data).

### AI analysis with Gemini (GDPR)

Image suggestions come from **Gemini** (Google GenAI) through Spring AI. Without a key the backend
uses a fixed placeholder suggestion and sends nothing to Google, so a key is optional for
development. CI never calls Gemini.

**Get your own free key** (each teammate uses their own, never a shared one):

1. Go to <https://aistudio.google.com/apikey> and sign in with a Google account.
2. Accept the terms and create an API key (AI Studio creates a Google Cloud project for you; no
   billing account is needed for the free tier).
3. Put it in your local `.env` (git-ignored) or your run configuration's environment:
   `GOOGLE_API_KEY=...`. Optionally set `GEMINI_MODEL` (default `gemini-3.8-flash`).
4. Never commit the key or paste it into issues, PRs or chats. If it leaks: delete it in AI Studio
   and create a new one.

Free-tier limits are per Google project and can change; check yours at
<https://aistudio.google.com/rate-limit>. When the quota is used up (HTTP 429), after a timeout
(20 s) or on any other error, the API still answers `200` with `"suggestion": null`.

**GDPR – read before you send any image:**

- **On the free tier Google may use prompts and images to improve its products** (Google's
  pricing page: "Used to improve our products: Yes" for the free tier, "No" for paid). Use **only
  test images without people, faces or licence plates**, and never real citizens' images.
- **Only an "AI copy" is sent, never the original:** the image is decoded, turned upright,
  downscaled to at most 1600 px and re-encoded as JPEG, so only pixels and the prompt leave the
  backend. **EXIF and GPS are never sent** (the copy has no metadata, and it is checked by the
  metadata stripper before sending). The original stays untouched in Garage.
- **Licence plates are redacted in text**: Swedish plate numbers in the AI's answer become
  `[registreringsnummer]`, and the prompt tells the model never to describe people or plates.
- **Images are stored privately** in Garage (no public access, short-lived presigned URLs only).
- **Production would need a paid tier** (content not used to improve Google's products, with a
  data processing agreement) **or another provider**. The provider sits behind the `ImageAnalyzer`
  interface in `se.kommunfix.ai`, so it can be replaced without touching other packages.

### HEIC support (iPhone photos)

The AI copy decodes JPEG, PNG and WebP in pure Java. **HEIC** (the iPhone default) needs the
native library **libheif**, used through Java's FFM API (NightMonkeys `imageio-heif`). The backend
Docker image and CI already include it. To get HEIC suggestions when you run the backend from
IntelliJ or `./mvnw`, install it once:

```bash
brew install libheif                                   # macOS (Homebrew)
sudo apt install libheif-dev libheif-plugin-libde265   # Ubuntu / Debian / WSL
```

That's all: the **Backend** run configuration, `spring-boot:run` and the tests already pass
`--enable-native-access=ALL-UNNAMED` and a `java.library.path` covering Homebrew and Debian/Ubuntu.
On Windows, run the backend in Docker (`docker compose --profile app up -d --build`). Without
libheif everything else works; HEIC images are still stored, but get `"suggestion": null`, and the
startup log says `HEIC: NO, libheif not found`. `./mvnw verify` needs libheif, because a test
decodes a real HEIC photo.

### From the command line

Run from the repository root:

```bash
./mvnw verify                          # build, tests + all quality gates (same as CI)
./mvnw spotless:apply                  # fix formatting
./mvnw -pl backend spring-boot:run     # run the backend (loads .env, HEIC via libheif)
curl http://localhost:8080/api/health  # → {"status":"ok"}
```

`./mvnw verify` needs Docker running: the tests start their own PostGIS (and Garage) containers.
They never use your local database or `.env`.

The backend needs the PostGIS database: create `.env` once (`./scripts/init-env.sh`) and start
it with `docker compose up -d --wait db` (or `docker compose up -d` for Garage too) before
`spring-boot:run`. The `-Dspring.config.import=…` flag above loads `.env` from the repository root,
including the `POSTGRES_*` values, so nothing has to be exported; without the flag the backend has
no database password. Flyway creates or updates the tables at startup.

If the backend stops at startup with `password authentication failed for user "kommunfix"`, `.env`
was not loaded (missing flag), or the database volume was created with another password, for
example before `init-env.sh` replaced `change-me` (`docker compose down -v` wipes the volume). With
`Connection to localhost:5432 refused`, the database is not running (or `POSTGRES_PORT` differs).

## Data sources

- **Municipality borders:** "Kommun, län och rike Nedladdning", © Lantmäteriet, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) (Lantmäteriet's "Användningsvillkor för
  värdefulla datamängder"). **The data has been processed:** the borders are simplified (10 m
  tolerance) and rounded to 1 m, and only the municipality code and name are kept. Generated into
  `V5__insert_municipalities.sql` by `scripts/municipalities/generate-migration.sh`; details in
  [docs/api-municipalities.md](docs/api-municipalities.md).

## Repository layout

```
pom.xml             Root Maven parent + aggregator (modules: backend); enforces Java 25
mvnw, .mvn/         Maven wrapper, run from the repo root
.run/               Shared IntelliJ run configurations (Backend, All tests)
backend/            Spring Boot 4 (Java 25), package se.kommunfix
frontend/           React + Vite + TypeScript (npm ci, npm run lint, npm test, npm run build)
infra/garage/       Garage config + bucket setup guide
docker-compose.yml  PostGIS + Garage (+ garage-init, optional backend) for local development
scripts/init-env.sh Creates .env with random secrets
.env.example        Template for local config (no real secrets)
```

## How we work

- **[AGENTS.md](AGENTS.md):** architecture, TDD (Red → Green → Refactor), the test rule, security/GDPR
  and what needs human approval. Applies to humans and AI agents.
- **[CONTRIBUTING.md](CONTRIBUTING.md):** branches (`feature/`, `fix/`, `chore/`), Conventional
  Commits, merging.
- **CI is the merge gate:** a PR merges when all required checks pass (`ci`, `frontend`, `codeql`,
  `gitleaks`, `test-guard`, `migration-guard`). Changes in another member's area need their
  approval, and checks are never weakened or skipped to get green.
