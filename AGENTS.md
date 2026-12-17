# AGENTS.md: rules for AI coding agents (and humans)

## Active branch until the presentation 2026-12-18

- **All work happens on the branch `demo`.** Branch from `demo` and open every PR against `demo`,
  never against `main`.
- **`main` is frozen.** It gets no new PRs until after the presentation.
- **Stop and tell the human** if you find yourself on a branch made from `main`, or working on a PR
  that targets `main`. Do not go on until they answer.
- **Migrations are allowed on `demo`.** `V8__road_owners.sql` (road owners, Trafikverket routing)
  is taken; **Lenson's login starts at `V9`**, and later migrations take the next free number after
  that. To run `main` again locally, reset the database volume ([docs/demo.md](docs/demo.md)).
- **Login reuses `se.kommunfix.verification` for email codes** (`VerificationService.sendCode`
  and `confirm`) instead of building its own. Accounts have no email verification, so **the code
  applies to every reporter, logged in or not**; `Case.markReporterVerified()` is called only by a
  confirmed code (decided 2026-12-17).

This file is the single source of truth for how AI agents (Claude, Copilot, Codex, Cursor, …) work in
this repo. `CLAUDE.md` only points here. Read it fully before making changes.

## 1. What KommunFix is

A national web app where citizens photograph problems in public spaces (potholes, broken
streetlights, fallen trees, …). Flow: the image is stored privately in Garage (S3) → EXIF/GPS is
extracted → Spring AI suggests title, description and category → the user confirms the position on a
map → PostGIS finds the responsible municipality from boundaries → the user approves → the case is sent
by email (or to a simulated recipient) and saved with history. Full description: [README.md](README.md).

## 2. Architecture overview

```
 Browser ──HTTPS──▶  frontend/  (React + Vite + TypeScript, chosen by the frontend owner)
                          │  calls /api/...  (no secrets in the frontend)
                          ▼
                     backend/   Spring Boot 4, Java 25, package se.kommunfix
                      │      │            │
             JDBC/SQL │      │ S3 API     │ Spring AI
                      ▼      ▼            ▼
                PostGIS    Garage      AI provider
                (db)       (images,    (free, NOT chosen yet;
                           private)     backend-only API key)
```

Backend services, one package each under `se.kommunfix` (organise by feature, not by layer):

| Service | Package | Responsibility |
|---------|---------|----------------|
| User | `se.kommunfix.user` | Accounts (CITIZEN, STAFF), login session, CSRF, lockout, the security configuration. Minimal personal data. |
| Case | `se.kommunfix.cases` | Create/approve/store cases, statuses, history. |
| Storage | `se.kommunfix.storage` | Garage S3 upload/download, private bucket, presigned URLs. |
| AI | `se.kommunfix.ai` | Spring AI image analysis → suggested title/description/category. Hide the provider behind an interface. |
| Geo | `se.kommunfix.geo` | Coordinates, map position validation, PostGIS spatial queries. |
| Municipality | `se.kommunfix.municipality` | Municipality boundaries + contact details; point → municipality. |
| Metadata | `se.kommunfix.metadata` | EXIF/GPS extraction; strip sensitive metadata. |
| Notification | `se.kommunfix.notification` | Send approved cases by email or to a simulated recipient. |
| Rate limit | `se.kommunfix.ratelimit` | Requests per client and minute on `POST /api/images/analyze` (together with `POST /api/images/{objectKey}/suggestion`) and `POST /api/cases`; its own servlet filter, not part of any security config. |

(`cases` because `case` is a Java keyword.) `cases`, `storage`, `ai`, `metadata`, `notification`,
`municipality` and `user` exist (`notification` with a simulated sender and an email sender to the MailDev test mailbox; `municipality` with
Lantmäteriet's borders for all 290 municipalities and placeholder addresses, see
[docs/api-municipalities.md](docs/api-municipalities.md); `user` with accounts and Spring Security,
see [docs/api-accounts.md](docs/api-accounts.md)); `geo` does not exist yet. Create them test-first as features arrive.

| Part | Where | Notes |
|------|-------|-------|
| Backend API | `backend/` | Spring Boot 4.2 (Spring Framework 7, Jackson 3), Java 25. The root `pom.xml` is its parent (inherits `spring-boot-starter-parent`) and enforces Java 25 and the wrapper's Maven version with `maven-enforcer-plugin` before anything compiles. Built with the root Maven wrapper. Deps today: webmvc, validation, actuator, security (Spring Security: session login, CSRF, bcrypt; config in `se.kommunfix.user.SecurityConfiguration`), data-jpa + Flyway + PostgreSQL driver (cases in PostGIS), AWS SDK v2 `s3` (Garage), `spring-boot-starter-mail` + `angus-mail` (email to the MailDev test mailbox; the mail sender is built in `notification`, never through `spring.mail.*`), metadata-extractor (EXIF/GPS, `se.kommunfix.metadata.MetadataService`: never throws on broken EXIF, ignores invalid and 0,0 coordinates, never logs values). |
| Frontend | `frontend/` | React + Vite + TypeScript (chosen by the frontend owner). Tests: Vitest + Testing Library (`npm test`). Calls `/api/...` on its own origin: Vite's proxy with `npm run dev`, Nginx in Docker (`frontend/Dockerfile`, `frontend/nginx.conf`); see `docs/frontend-dev.md`. |
| Database | `docker-compose.yml` → `db` | `postgis/postgis`. Schema only via Flyway migrations in `backend/src/main/resources/db/migration` (see §4a). |
| Object storage | `docker-compose.yml` → `garage` | Garage S3. Setup is automatic: the one-shot `garage-init` service (`infra/garage/init.sh`, admin API) creates the layout, bucket and the backend key from `.env` (`./scripts/init-env.sh` generates it); see `infra/garage/README.md`. `docker compose --profile app` also runs the backend (`backend/Dockerfile`) and the frontend (`frontend/Dockerfile`). Backend: `se.kommunfix.storage.StorageService` (UUID keys, JPEG/PNG/WebP by file signature (HEIC rejected), max 10 MB, private objects + presigned URLs); config `S3_*` env vars. Integration tests run a real Garage container (Testcontainers). |
| AI analysis | `se.kommunfix.ai` | Provider-independent core: `ImageAnalyzer` interface, `SuggestionParser` (strict JSON, licence plates redacted), prompt in `ai/case-suggestion-prompt.txt`, `AiImageConverter` (the AI copy, made from the stored JPEG: max 1600 px, JPEG q85, no metadata), `MetadataStripper` (final safety net: no metadata/GPS ever reaches the AI). `GeminiImageAnalyzer` (Spring AI 2.1, Google GenAI chat model, 20 s timeout per call; `GeminiRetry`: 503/429/timeout retried twice with 1 s/2 s backoff, then one try with the fallback model; other errors are not retried; any final error → no suggestion; logs duration and which model answered, and on failure root cause, HTTP status and Google's error code/message, key masked) when `GOOGLE_API_KEY` is set; otherwise `FakeImageAnalyzer`. Config: `GOOGLE_API_KEY`, `GEMINI_MODEL` (default `gemini-3.8-flash`), `GEMINI_FALLBACK_MODEL` (default `gemini-2.5-flash`). Tests never call Gemini (mocked `ChatModel`, local HTTP stub); `GeminiSmokeIT` is a manual opt-in smoke test. |
| Image conversion | `se.kommunfix.imaging` | `HeicConverter`: turns HEIC uploads into JPEG with `heif-convert` (libheif, in the backend's Docker image) before everything else, so storage and the AI only see JPEG. `JpegNormalizer`: decodes JPEG/PNG/WebP in pure Java (TwelveMonkeys for WebP), applies the EXIF orientation, downscales and writes a JPEG without any metadata. `forStorage()` (max 2560 px, q88) makes the only stored copy (originals are never stored, GDPR); the AI copy (1600 px) is made from it. |
| Test mailbox | `docker-compose.yml` → `maildev` | `maildev/maildev`, SMTP 1025, web UI <http://localhost:1080>; never relays. Integration tests run the same image (Testcontainers, tag read from `docker-compose.yml`). |
| CI | `.github/workflows/ci.yml` | `./mvnw verify` from the repo root; frontend job always runs lint, test and build. |

Endpoints today: `GET /api/health` → `{"status":"ok"}`, `POST /api/cases`, `GET /api/cases/{id}`, `POST /api/cases/{id}/submit` and `GET /api/cases/{id}/events` (create/read a case, approve it, read its history; every case gets the municipality at its position and a position in no municipality is 400; a background job in `cases` delivers approved cases, addressed to the case's municipality, by email to the MailDev test mailbox (`NOTIFICATION_SENDER=email`) or to a simulated recipient, with automatic retries (a permanent error goes straight to `NEEDS_ATTENTION`) and deletes drafts not submitted within 24 hours, see [docs/case-lifecycle.md](docs/case-lifecycle.md); tables `cases` and `case_events`; documented in [docs/api-cases.md](docs/api-cases.md)), `POST /api/images/analyze` (upload → EXIF/GPS metadata → private storage; documented in [docs/api-images.md](docs/api-images.md)), `GET /api/images/{objectKey}` (streams the stored JPEG from Garage through the backend; not protected yet, see [docs/security.md](docs/security.md)), `POST /api/recipients/lookup` (position and category → who a case would go to: Trafikverket for a road case on a state road, else the municipality; table `road_segments` from NVDB; documented in [docs/api-road-owners.md](docs/api-road-owners.md)), and `POST /api/municipalities/lookup` (position → municipality code and name, table `municipalities`; answers 404 everywhere until boundary data is added; documented in [docs/api-municipalities.md](docs/api-municipalities.md)), the accounts API `GET /api/auth/csrf`, `POST /api/auth/register`, `/login`, `/logout`, `GET /api/me` (table `users`; documented in [docs/api-accounts.md](docs/api-accounts.md)), `GET /api/me/cases` and `POST /api/cases/{id}/claim` (CITIZEN; the claim moves an anonymous case into the account and needs its case key), and `GET /api/staff/cases/needs-attention`, `POST /api/staff/cases/{id}/resend` (STAFF). A case, its history and its email code steps open only for its anonymous reporter's case-key cookie or its owning citizen (`cases/CaseAccess`); every path not listed in `SecurityConfiguration` is refused; who may call what is tested by `user/SecurityAccessTest`.

## 3. Development workflow: TDD (Red → Green → Refactor)

All production code is written test-first:

1. **Red:** write a small test for the next piece of behaviour. Run it and **see it fail** for the
   right reason (e.g. 404, assertion failure, not a compile error in unrelated code).
2. **Green:** write the *minimum* production code to make that test pass. Run the full suite.
3. **Refactor:** clean up code and tests while keeping everything green.
4. Repeat in small steps. Commit at green.

Run everything CI runs: `./mvnw verify` (from the repo root). This runs the tests plus all quality
gates (see §7). Fix formatting with `./mvnw spotless:apply`.

### The test rule (non-negotiable)

- **Never modify, delete, skip, disable or weaken a test to make code pass.** Change the production
  code instead. This includes `@Disabled`, `assumeTrue`, commenting out, loosening assertions,
  `-DskipTests`, `-Dmaven.test.failure.ignore`, excluding tests in build config, or catching the
  failure.
- Tests may only change when **requirements change**, and only with **explicit human approval**.
  State in the PR which tests changed and which requirement change justifies it.
- Adding *new* tests is always welcome.
- If a test seems wrong, stop and ask a human. Don't "fix" it yourself.
- Enforced by the `test-guard` check: a PR that modifies, moves or deletes existing test files fails
  unless a human adds the label **`tests-change-approved`**. Agents never add that label themselves.
- Architecture rules are tests too (`backend/src/test/java/se/kommunfix/architecture/`): new rules
  are written test-first, and existing rules follow the same test rule.

## 4. Security & privacy

- **No secrets in the frontend.** No API keys, S3 credentials or AI keys in frontend code, frontend
  env files or anything shipped to the browser. The browser only talks to `/api/...`.
- **No secrets in git.** Real values live in `.env` (git-ignored). `.env.example` contains
  placeholders only. If a secret is committed by mistake: tell a human, rotate it, and don't just
  delete the line.
- **Images are private by default.** Never enable public/website access on the Garage bucket. Serve
  images through authorised backend endpoints or short-lived presigned URLs.
- **GDPR.** Reports may contain personal data: names, contact details, precise locations, and faces
  or licence plates in images. Collect only what is needed, document why, keep it no longer than
  needed, support deletion, never log personal data or image contents, and only send to the AI
  service the minimum required (prefer providers/settings that don't retain or train on data).
  Strip EXIF/GPS metadata from images unless explicitly needed. The free Gemini tier may use what
  is sent to improve Google's products: send only test images without people or licence plates;
  production needs a paid tier or another provider (README, "AI analysis with Gemini").
- Validate all input on the backend (`spring-boot-starter-validation`); never trust the client.
- Expose only the actuator endpoints that are needed (currently `health`).
- **Read [docs/security.md](docs/security.md) and [docs/case-lifecycle.md](docs/case-lifecycle.md)
  before changing anything in `se.kommunfix.cases`, `se.kommunfix.notification` or access control**
  (login, case keys, who may read or change a case). They list what is built, what is planned and
  where.

## 4a. Database

- **Real PostGIS in tests.** Repository and integration tests use **Testcontainers with the real
  `postgis/postgis` image** (the same image as `docker-compose.yml`). Never H2 or any other
  in-memory/embedded database: they lack PostGIS and behave differently from PostgreSQL, so tests
  go green on code that fails in production. Enforced by `repo-hygiene` (`ci`): H2 as a dependency
  fails the build.
- **Schema changes only via Flyway migrations** in `backend/src/main/resources/db/migration`
  (`V<n>__<description>.sql`). Never let Hibernate create or change the schema:
  `spring.jpa.hibernate.ddl-auto` must be `validate` or `none`, in every profile, test and env var.
  Enforced by `repo-hygiene` (`ci`): `create`, `create-drop` or `update` anywhere fails the build.
- **Never edit, delete or rename an applied migration**; add a new one with the next version number
  instead. Flyway checksums every applied migration, so changing one breaks every database that ran
  it. Enforced by the `migration-guard` check, which has **no override label**: the fix is always a
  new migration.
- Every schema change still needs explicit human approval (§5).

## 5. Changes that require explicit human approval

An agent must **stop and ask** before:

- Adding, removing or upgrading **dependencies** (Maven, npm, Docker images, GitHub Actions).
- Any **database schema** change (tables, columns, indexes, migrations, extensions).
- Changing **CI** (`.github/workflows/`) or build configuration that affects CI.
- Changing **security configuration** (auth, CORS, CSP, actuator exposure, bucket policies, secrets
  handling, `garage.toml`).
- Changing, deleting or skipping **tests** (see §3).

When approval is needed: explain what and why in the PR description and wait. Approval is given
by a human in the PR (an approving review or comment; for test changes the `tests-change-approved`
label). Weakening a quality gate (see §7) always needs approval.

## 6. Conventions

- Branches, commits and merging: see `CONTRIBUTING.md` (`feature/`, `fix/`, `chore/`, Conventional
  Commits, merge when all required checks pass, never push to `main`).
- Java package root: `se.kommunfix`, organised by feature (e.g. `se.kommunfix.health`,
  `se.kommunfix.report`) rather than by layer.
- Formatting: google-java-format (AOSP style), enforced by Spotless; `.editorconfig` for the rest.
- Keep PRs small and focused; fill in the PR template checklist.

## 7. Quality gates and merging

**CI is the merge gate.** A PR to `main` is merged when **all required checks pass**. There is no
general required human review, which is exactly why the checks are strict.

| Required check | Workflow | What it enforces |
|----------------|----------|------------------|
| `ci` | `ci.yml` | `./mvnw verify` from the root: tests, ArchUnit rules, Spotless (google-java-format), SpotBugs (Max effort, Medium threshold), JaCoCo ≥ 80% line coverage; repo hygiene (no tracked `.idea/`, frontend in `frontend/`, no H2 dependency, `ddl-auto` never `create`/`create-drop`/`update`); `node:test` tests for `.github/scripts/`; `docker compose config -q` for `docker-compose.yml`; Docker smoke test (`.github/scripts/docker-smoke.sh`: builds `backend/Dockerfile`, starts `docker compose --profile app` in its own project and requires `/api/health` → ok within 180 s; then builds `frontend/Dockerfile` and requires Nginx to serve `index.html` and proxy `/api/health`; no image is pushed) |
| `frontend` | `ci.yml` | `npm ci`, then **always** `npm run lint`, `npm test` (Vitest) and `npm run build`; fails if `frontend/package.json` or any of those scripts is missing |
| `codeql` | `codeql.yml` | CodeQL analysis of Java and JavaScript/TypeScript (`security-and-quality`), full code base on PRs too (diff-informed analysis off); fails on any security alert (any level) or any error/warning (`.github/scripts/codeql-gate/`). A false positive only passes after a human dismisses that alert in GitHub (Security → Code scanning) |
| `gitleaks` | `gitleaks.yml` | No secrets anywhere in the git history |
| `test-guard` | `test-guard.yml` | No existing test modified/moved/deleted without the `tests-change-approved` label |
| `migration-guard` | `migration-guard.yml` | No existing Flyway migration (`backend/src/main/resources/db/migration`) modified, deleted or renamed. No override: fixes go in a new migration |

Architecture rules (ArchUnit, run by `ci`):

- Controllers must not access repositories directly; they go through services.
- Only `se.kommunfix.ai` may depend on Spring AI (`org.springframework.ai..`).
- No dependency cycles between service packages (`se.kommunfix.<service>`).

### CI report comment

Every PR gets **one** sticky comment from the `ci-report` workflow, updated on every run:

- **A required check failed:** every failure explained in Swedish (check, file/line, why, how to
  fix), ending with a copy-paste English prompt for an AI agent.
- **Checks still running or not started:** "⏳ Kontrollerna körs…" with the done and waiting checks.
  Never green while anything is pending or missing.
- **All required checks passed and the PR is actually mergeable:** exactly "✅ Allt grönt – klicka Squash and merge".
- **Other merge blockers** are listed too, and also go into the agent prompt: unresolved review
  conversations (file, line, author, text; for CodeQL threads the rule and message), branch behind
  `main` ("Update branch"), merge conflicts, draft. Never green while any of these exists, while
  GitHub is still computing mergeability, or when the comparison with `main` could not be made.
  A **merge conflict** lists the conflicting files and prompts "Merge origin/main into <branch>,
  resolve the conflicts in <files> keeping both sides' intent, run ./mvnw verify, push."; **behind
  `main`** prompts "Update branch" or the same merge.
- **When it refreshes:** after each required check run (also after "Update branch"), after review
  activity (`review-events` workflow), on every push to `main` (all open PRs, at once, so no PR
  keeps an old "✅ Allt grönt"; and again when `main`'s checks finish), every 10 minutes (GitHub may
  delay or skip schedules) and on manual runs. Resolving a conversation has **no GitHub Actions event**, and `pull_request`
  workflows do not run during a merge conflict, so those updates appear on the next scheduled run
  (or run `ci-report` manually under Actions).

The required checks include GitHub's code scanning check `CodeQL` (app `github-advanced-security`),
which can finish after the `codeql` job; ci-report waits up to ~5 minutes for it. Like the merge
gate, it counts neutral/skipped as passed.

It runs on `workflow_run` and pushes to `main`, reads job logs through the API and never checks out
or executes PR code. For a conflicting PR it only fetches `main` and `refs/pull/<n>/head` into a
throw-away bare repository and lists the files with `git merge-tree` (an in-memory merge). The parser lives in
`.github/scripts/ci-report/` and is tested with `node --test ".github/scripts/**/*.test.mjs"`
(sample logs in `fixtures/`); new failure types are added test-first with a real log sample.

### Never weaken or skip checks to get green

If a check fails, **fix the code**. Never, to get a green build:

- skip, disable or remove a check, job, plugin, rule or test (`-DskipTests`, `-Dspotless.check.skip`,
  `-Dspotbugs.skip`, `-Djacoco.skip`, `continue-on-error`, `if: false`, `@Disabled`, …);
- lower a threshold (coverage minimum, SpotBugs threshold/effort, CodeQL query suite);
- add exclusions (`spotbugs-exclude.xml`, JaCoCo excludes, gitleaks allowlists, ArchUnit
  `ignoreDependency`, `@SuppressFBWarnings`, `// codeql[...]`), or
- rename a required job (that silently removes it from branch protection).

Changing a gate is a CI/security change: it needs explicit human approval with a written reason in
the PR (§5).

### Ownership areas

`.github/CODEOWNERS` maps these areas to GitHub users, so the owner is requested as reviewer
automatically.

Changes in **another member's area need that member's approval** in the PR (an approving review),
even when all checks are green.

| Area (role) | Owns |
|-------------|------|
| Backend / business logic | `se.kommunfix.user`, `.cases`, `.municipality`, `.road`, `.notification`, `.health`, DB schema/migrations, municipality boundary data, road owner data |
| Frontend / GeoData | `frontend/`, `se.kommunfix.geo` |
| AI / integration / CI/CD | `se.kommunfix.ai`, `.metadata`, `.storage`, `.ratelimit`, `.github/`, build config (`pom.xml`, quality gates), `docker-compose.yml`, `infra/` |

Shared files (`README.md`, `AGENTS.md`, `CONTRIBUTING.md`) and cross-cutting changes need approval
from every affected area's owner.
