# Security

Author: Lenson Gonzalez (@lenzxn)
Purpose: what KommunFix protects today, what it does not protect yet, and how we plan to close the gaps.

Every item is marked **BUILT** (in the code now, with the file that does it) or **PLANNED** (designed, not built).
Every PLANNED row says where it is planned: **Block E** (case key and accounts), the **Delivery block**, **Deployment**, or the owner of that area.
Paths are relative to `backend/src/main/java/se/kommunfix/` unless they start with a top-level folder.

## 1. Principles

| # | Principle | What it means in practice |
|---|-----------|---------------------------|
| P1 | **The backend enforces every rule.** | The frontend is never trusted. Hiding a button is not security: anyone can send the same HTTP request with `curl`. Every check happens in the backend. |
| P2 | **Nothing secret goes to the frontend.** | API keys, database passwords and storage keys stay on the server. The browser only gets what the user may see. |
| P3 | **As little personal data as possible.** | Collect only what a case needs. Log ids and error types, never content. Images, descriptions and positions can identify a person. |

## 2. Protected today

| Protection | Status | Where |
|------------|--------|-------|
| All input is validated on the backend: case fields (required, length, coordinate ranges, known category), ids must be UUIDs, images are checked by size and by their real file content (magic bytes), not only the declared type; a municipality lookup position has the same coordinate ranges. | BUILT | `cases/CreateCaseRequest.java`, `cases/CaseService.java`, `storage/ImageValidator.java`, upload limits in `backend/src/main/resources/application.properties`, `municipality/MunicipalityLookupRequest.java` |
| Error responses never echo client input. They name invalid fields only; a bad id is reported as `/api/cases`, not as the text that was sent. | BUILT | `cases/CaseProblemHandler.java`, `image/ImageProblemHandler.java`, `storage/ImageValidator.java`, `municipality/MunicipalityProblemHandler.java` |
| Personal data is never logged. Every log line in the backend holds only a case id or an error type; the simulated and the email sender do not log the municipality's address either, and SMTP replies (which can quote it) are never copied into a message or a log. The background jobs log exception types, never messages (a database message can quote a row). | BUILT | `cases/CaseDeliveryService.java`, `cases/DraftCleanupService.java`, `cases/CaseJobs.java`, `notification/SimulatedCaseSender.java`, `notification/EmailCaseSender.java`, `ai/CaseSuggestionService.java`, `ai/GeminiImageAnalyzer.java`; `notification/CaseMessage.java` prints only the id even if logged by mistake; the municipality lookup logs nothing (`municipality/MunicipalityService.java`) |
| Secrets live only in `.env`. Code and config read them from the environment, with no default values. `.env` is git-ignored, and CI scans every push for leaked secrets. | BUILT | `backend/src/main/resources/application.properties`, `.gitignore`, `scripts/init-env.sh`, `.github/workflows/gitleaks.yml` |
| Images are private. The bucket is never public; reading an image needs a short-lived signed URL (5 minutes by default). | BUILT | `storage/StorageService.java`, `infra/garage/init.sh` |
| A case is not sent twice, also with two backend instances. Submit only stores the case (its row is locked, so a second submit is refused with `409`). The background delivery claims due cases with `FOR UPDATE SKIP LOCKED` and holds each for a lease, so no other worker picks it; the sender runs outside any transaction. Delivery is *at least once*: a crash between sending and recording sends the case again after the lease ([case-lifecycle.md](case-lifecycle.md)). | BUILT | `cases/CaseRepository.java` (`findLockedById`, `findDueForDelivery`), `cases/CaseSubmissionService.java`, `cases/CaseDeliveryService.java`; proven by `CaseSubmissionConcurrencyTest` |
| Drafts that are never submitted do not keep personal data: after 24 hours the case, its history and its image are deleted. The image is deleted first; if that fails, the draft stays for the next run, so no image is left that nothing points to. | BUILT | `cases/DraftCleanupService.java` |
| The draft clean-up cannot be used to delete someone else's image: an image that another case also points to is kept. | BUILT | `cases/DraftCleanupService.java`, `cases/CaseRepository.java` (`existsByImageKeyAndIdNot`); proven by `DraftCleanupServiceTest` |
| Status changes only go through one rule, `CaseStatus.canChangeTo`. A forbidden change gives `409` and changes nothing. | BUILT | `cases/CaseStatus.java`, `cases/Case.java` (`changeStatusTo`) |
| No case can reach a real municipality. Besides the database rule below, the email sender refuses any recipient or sender address outside `kommunfix.example` (a constant in code, not a setting), and the local mail server (MailDev) never relays. The mail sender's protocol log (`mail.debug`) is always off. | BUILT | `notification/RecipientGuard.java`, `notification/EmailCaseSender.java`, `notification/NotificationConfiguration.java`, `docker-compose.yml` (`maildev`) |
| No municipality can hold a real address yet. The database refuses any contact address outside the reserved `kommunfix.example` domain; allowing real ones needs a new, approved migration. | BUILT | `backend/src/main/resources/db/migration/V3__create_municipalities.sql` (`municipalities_contact_email_placeholder`) |
| A position never goes in a URL. The municipality lookup is `POST` with the position in the body (`GET` gives `405`), so it does not end up in browser history or server logs. | BUILT | `municipality/MunicipalityController.java`; proven by `MunicipalityControllerTest` |
| An uploaded original is never kept. HEIC must be a file while it is converted: it is in a private temporary folder for at most 20 seconds, and the folder is always deleted. | BUILT | `imaging/HeicConverter.java`; proven by `HeicConverterTest` |
| `X-Forwarded-*` headers are trusted, so that links say `https` behind the tunnel. Nginx passes the incoming `X-Forwarded-Proto` (its own scheme only when the header is missing) and `X-Forwarded-Host` on to the backend. This is only safe while the backend and Nginx can be reached just via localhost and the tunnel: never open their ports to a network. | BUILT | `backend/src/main/resources/application.properties`, `frontend/nginx.conf`, `docker-compose.yml` (binds to `127.0.0.1`); proven by `ForwardedProtoTest` and the Docker smoke test (`.github/scripts/docker-smoke.sh`) |
| Only the health actuator endpoint is exposed. | BUILT | `backend/src/main/resources/application.properties` |
| **HTTPS.** Outside the computer the app is only reachable through the Cloudflare tunnel: HTTPS from the browser to Cloudflare, Cloudflare Access login in front, and an encrypted tunnel to `cloudflared` on the host. Only the last hop, from `cloudflared` to Nginx on `localhost`, is plain HTTP, and every port binds to `127.0.0.1`. The backend honours `X-Forwarded-Proto`, so the request counts as https. | BUILT | the tunnel and Access are set up in Cloudflare (not in this repo); `docker-compose.yml` (binds to `127.0.0.1`), `backend/src/main/resources/application.properties` (`server.forward-headers-strategy`); proven by `ForwardedProtoTest` |
| **The stored image has no metadata.** Only a normalised JPEG is stored (upright, at most 2560 px, no EXIF, GPS or camera data), made after the position is read. The upload itself is never stored. | BUILT | `imaging/JpegNormalizer.java` (`forStorage`), `image/ImageAnalysisService.java`; proven by `JpegNormalizerTest`, `ImageAnalyzeControllerTest` (`onlyAJpegWithoutExifOrGpsIsStoredNeverTheOriginal`) |
| **No Swagger UI and no OpenAPI document.** springdoc is removed, so `/swagger-ui.html` and `/v3/api-docs` answer `404` and do not list the endpoints to anyone on the internet. The API is documented in `docs/api-*.md`. | BUILT | `backend/pom.xml`; proven by `SwaggerRemovedTest` (also checks that no class of ours uses the swagger annotations) |
| **Rate limit per client.** `POST /api/images/analyze` and `POST /api/images/{objectKey}/suggestion` ("Kör AI igen"): 20 a minute together. `POST /api/cases`: 10 a minute (settings `kommunfix.rate-limit.*`). Over the limit: `429` problem detail "För många försök, vänta en stund" with `Retry-After`, and the request never reaches the controller. The client is `CF-Connecting-IP` (set by Cloudflare) when present, otherwise the remote address. Addresses are kept in memory for one minute only and are never logged. A sliding window; a refused request does not prolong the wait. | BUILT | `ratelimit/RateLimitFilter.java`, `ratelimit/SlidingWindowRateLimiter.java`, `ratelimit/RateLimitConfiguration.java`; proven by `RateLimitFilterTest`, `SlidingWindowRateLimiterTest`, `RateLimitIntegrationTest` |
| **A case opens only for its reporter.** An anonymous reporter proves it with the case key (section 4), a logged-in citizen with the account that owns the case. One method decides, whichever proof is presented; anyone else gets `404`, the same as for an unknown case. | BUILT | `cases/CaseAccess.java`, `cases/CaseKey.java`, `cases/CaseProof.java`; proven by `CaseKeyApiIntegrationTest`, `CaseAccessTest` |
| **Accounts (optional).** Email and password; passwords are 12–64 characters (at most 72 bytes) and stored as bcrypt (cost 12) behind Spring Security's `{bcrypt}` prefix, so a later algorithm can be added without a migration. Registration always creates a CITIZEN. | BUILT | `user/AccountService.java`, `user/PasswordPolicy.java`, `user/AccountConfiguration.java` |
| **Session cookie, not a token in browser storage.** After login the browser holds `KF_SESSION`: `HttpOnly`, `SameSite=Strict`, `Secure` (on unless `KOMMUNFIX_COOKIE_SECURE=false`), 30 minutes idle, never in a URL. Every login gets a new session id (session fixation). | BUILT | `backend/src/main/resources/application.properties`, `user/LoginSessions.java` |
| **CSRF token** for every unsafe request that carries a session, and for every `/api/auth/**` request (login CSRF). Spring Security's token, sent by the frontend from the readable `XSRF-TOKEN` cookie as the `X-XSRF-TOKEN` header; a new token at every login. Anonymous requests without a session need no token, so reporting works as before. CSRF protection is never switched off. | BUILT | `user/SecurityConfiguration.java` (`csrfRequired`), `user/SecurityBeans.java`; proven by `AuthApiIntegrationTest`, `SecurityAccessTest` |
| **Lockout.** Five failed logins in a row lock the account for 15 minutes. A wrong password, an unknown email and a locked account get the same `401` and the same bcrypt work, so the answer does not reveal whether an email has an account. | BUILT | `user/AccountService.java` (`authenticate`), `user/Account.java`; proven by `AccountLockoutIntegrationTest`, `AccountServiceTest` |
| **Roles.** CITIZEN and STAFF. Staff accounts are never created through the API: the first comes from `KOMMUNFIX_STAFF_EMAIL` / `KOMMUNFIX_STAFF_PASSWORD` at startup (never in git, never logged); an existing staff account is never changed, and a citizen's email is never promoted. `/api/staff/**` is STAFF only. | BUILT | `user/StaffAccountInitializer.java`, `user/SecurityConfiguration.java`; proven by `StaffAccountInitializerTest`, `SecurityAccessTest` |
| **Deny by default.** Every path not listed in the security configuration is refused. Not logged in on a protected path gives `401`, the wrong role `403`; no login page, no HTTP Basic popup. Spring Security's firewall refuses malformed URLs with a `400` that never echoes the path. | BUILT | `user/SecurityConfiguration.java`, `user/ProblemRequestRejectedHandler.java`; proven by `SecurityAccessTest`, `FirewallRejectionTest` |
| Images sent to the AI have their metadata (GPS, camera) removed first. Licence plates are removed from AI text. | BUILT | `ai/MetadataStripper.java`, `ai/LicensePlateRedactor.java` |
| **The reporter's details stay with the case.** Name, email, phone and address are validated (no line breaks or control characters, one plain email address), stored on the case, and sent only to the municipality in its email. They are never in an API response, a problem, the history, a log line or anything sent to the AI (the AI only gets the image). Every class that holds them prints nothing about them (`toString`). | BUILT | `cases/ReporterRequest.java`, `cases/Reporter.java`, `cases/CaseProblemHandler.java`, `notification/CaseReporter.java`, `notification/CaseEmail.java`; proven by `CaseControllerTest`, `CaseVerificationIntegrationTest` (`theReporterIsNeverInTheApiNorInTheLog`), `CaseReporterTest`, `CaseEmailReporterTest` |
| **A guest's case is submitted only after the reporter's email address is confirmed** with a six-digit code ([Email verification](#email-verification)). Submit without it is `403`. | BUILT | `cases/CaseSubmissionService.java`, `cases/CaseVerificationService.java`, `verification/VerificationService.java`; proven by `CaseSubmissionVerificationTest`, `CaseVerificationIntegrationTest`, `VerificationServiceTest` |

## 3. Not protected yet

| Gap | Why it matters | Fix | Status | Planned in |
|-----|----------------|-----|--------|------------|
| **The rate limit trusts `CF-Connecting-IP` and is counted per instance.** | Anyone who reaches the backend without Cloudflare can send a new address with every request. Two backend instances would each allow the full limit. | Safe while the backend can only be reached through `localhost` and the tunnel (as for `X-Forwarded-*`). With several instances: a shared counter, or the limit at Cloudflare. | PLANNED | Deployment |
| **`POST /api/municipalities/lookup` has no rate limit.** | It only reads, and stores nothing, but it can still be called often. | Add it to the rate limit if it is misused. | PLANNED | Deployment |
| **No limit on login attempts per client.** | The lockout protects one account, not the service: a script can try one password against many emails. Cases and image uploads have a rate limit (above). | Add `POST /api/auth/login` and `POST /api/auth/register` to the rate limit. | PLANNED | AI / integration |
| **`GET /api/images/{objectKey}` serves any stored image to anyone who knows its key.** Garage itself stays internal: the backend streams the JPEG, only for UUID-format keys, with `Cache-Control: private`. | The key is a random UUID, but like a case id it can leak (URLs, logs, shared links), and the image can show a place or a person. | Login and the case key are built (Block E), so this endpoint **must be protected** now: serve an image only to whoever may open the case it belongs to (`CaseAccess`), or staff. Not changed in Block E: it is the storage owner's area; a proposal is in the Block E pull request. | PLANNED | Storage owner (AI / integration / CI/CD area), after Block E |
| **Any `imageKey` is accepted when a case is created.** Only its format is checked. | A case could point to an image someone else uploaded, if the key is known. | Check that the image exists and was uploaded by the same reporter (needs the upload to carry a proof, as the case does). | PLANNED | Storage owner, after Block E |
| **Sessions live in the backend's memory.** | A restart logs everyone out, and two backend instances do not share sessions (D5). | Spring Session in the database when there is more than one instance. | PLANNED | Deployment |
| **No password change or reset, no email verification, no account deletion, one staff account, no way to move an anonymous case into an account.** | A forgotten password means a new account; an email is not proven to belong to whoever registered it. | Out of scope for Block E (D11). | PLANNED | Later block |

## 4. The same security with or without an account

Reporting must work **without an account**. An account is a convenience, not a requirement.
Both paths prove the same thing: *"I am allowed to touch this case."*

### The case key

```
 create case ──▶ backend makes a random key ──▶ stores SHA-256(key) on the case
                                             └─▶ sends the key once, in a cookie
 later request ──▶ cookie carries the key ──▶ backend hashes it, compares ──▶ allow or 404
```

| Step | Rule | Status | Where |
|------|------|--------|------------|
| 1. Create | The backend generates a long random key (at least 256 bits, `SecureRandom`). | BUILT | `cases/CaseKey.java` (`generate`) |
| 2. Store | Only `SHA-256(key)` is saved on the case. The key itself is never stored or logged. | BUILT | `cases/CaseKey.java` (`hash`), column `cases.key_hash` (migration V10) |
| 3. Return | The key goes back **once**, in a cookie: `HttpOnly` (scripts cannot read it), `Secure` (HTTPS only), `SameSite=Strict` (not sent from other sites), with a set lifetime. | BUILT | `cases/CaseController.java`: `KF_CASE_KEY`, `Path=/api/cases/{id}`, 30 days |
| 4. Check | Every later request for that case must carry the key. The backend hashes what it receives and compares it with the stored hash in constant time. No match gives `404`, the same as an unknown case, so nothing is revealed. | BUILT | `cases/CaseAccess.java`, `cases/CaseKey.java` (`matches`, `MessageDigest.isEqual`) |
| 5. Scope | One key opens one case. Leaking one key exposes one case, not all of them. | BUILT | the cookie's path and `cases/CaseAccess.java` |
| 6. Account | Logging in is an optional *alternative* proof ("this case is mine"). The check sits in the same place in the backend either way: one method decides access, whichever proof is presented. | BUILT | `cases/CaseAccess.java`: the owner (`cases.owner_id`) or the key, never both on one case |
| 7. Transport | HTTPS with a certificate in production. | PLANNED | Deployment |

A plain SHA-256 is enough here: the key is long and random, so it cannot be guessed or reversed.
Slow password hashes (bcrypt) are for short, human-chosen passwords.

A case created before migration V10 has neither an owner nor a key: no one can open it through the API.
A case a logged-in citizen creates is owned and gets no key; a case staff create is anonymous and gets a key (D10).
Staff do not open cases through the reporter's endpoints (D9); they use `/api/staff/**`.

### Who may call what

| Endpoint | Who |
|----------|-----|
| `GET /api/health`, `/actuator/health` | anyone |
| `POST /api/images/analyze`, `POST /api/municipalities/lookup`, `POST /api/cases` | anyone |
| `GET /api/images/{objectKey}`, `POST /api/images/{objectKey}/suggestion` | anyone (gap, section 3) |
| `GET /api/cases/{id}`, `/events`, `POST /submit` | the case key holder or the owning citizen; otherwise `404` |
| `POST /api/cases/{id}/claim` | CITIZEN who also holds the case key; without the key `404` |
| `GET /api/auth/csrf`, `POST /api/auth/register`, `/login`, `/logout` | anyone (CSRF token required) |
| `GET /api/me` | logged in |
| `GET /api/me/cases` | CITIZEN |
| `GET /api/staff/cases/needs-attention`, `POST /api/staff/cases/{id}/resend` | STAFF |
| anything else | nobody |

Every unsafe request that carries a session also needs the CSRF token. The full table, with every
kind of caller, is `user/SecurityAccessTest.java`.

## 5. Threats

| Where the attacker gets in | What they get | Is it usable? | What stops it |
|----------------------------|---------------|---------------|---------------|
| **Steals the database** | Case contents and emails in plain text, key hashes and bcrypt password hashes. | Contents and emails: **yes**, they are readable. Key hashes: no, a random key cannot be recovered from its hash. Password hashes: only by guessing weak passwords slowly (bcrypt, cost 12). | Hashing keys and passwords. Database access only from the backend; secrets in `.env`. Case contents are not encrypted (see section 6). |
| **Eavesdrops on the network** | Requests and cookies, if not encrypted. | Only without HTTPS. | HTTPS in production; `Secure` cookies are never sent over plain HTTP. |
| **Runs a malicious script on our page (XSS)** | Can send requests *from the open page*, with the cookie attached by the browser. | Yes, while the page is open. It cannot **read or steal** the key (`HttpOnly`). | React escapes output by default, and the frontend never renders raw HTML (no `dangerouslySetInnerHTML` in `frontend/src`). PLANNED (Deployment): a Content-Security-Policy header. |
| **Another site triggers a request (CSRF)** | A request from the user's browser to our API. | No: the browser does not attach a `SameSite=Strict` cookie to a request started by another site, and a request with a session must also carry the CSRF token, which another site cannot read. | `SameSite=Strict` on every cookie, and the CSRF token for session requests and for login and registration. |
| **Guesses passwords** | An account, if its password is weak. | Five guesses per 15 minutes per account. | The lockout and the password length rule. A rate limit per client is PLANNED (section 3). |
| **Locks someone else out** | Five wrong passwords for a known email lock that account for 15 minutes. | Yes: the price of a lockout. Anonymous reporting still works. | The lock is short. A rate limit per client is PLANNED (section 3). |
| **Full control of the user's device** | Everything the user has: cookies, screen, keystrokes. | Yes. | Nothing in a web app can stop this. Out of scope. |

## 6. What is still possible

Said plainly:

- **A stolen database is readable.** Case texts, positions and image keys are stored in plain text. Encrypting them is not planned for the MVP.
- **A script on our page can act for the user while the page is open.** `HttpOnly` stops theft of the key, not its use.
- **A lost key is a lost case.** Without an account, a user who clears cookies or changes device cannot open the case again. That is the price of not needing an account.
- **A shared device is shared access.** Anyone using the same browser profile has the same cookie.
- **Anyone can lock an account for 15 minutes** by knowing its email (section 5).
- **A restart logs everyone out** while sessions live in memory (section 3).
- **Images are only as safe as the storage server.** Private bucket and signed URLs protect against outsiders, not against someone with the storage keys.
- **The recipient sees everything.** A municipality that receives a case gets its full content; that is the purpose of sending it.

## Email verification

`se.kommunfix.verification` sends and checks email codes. Cases use it before a guest's case is
submitted; **login is to use the same package for its email codes** instead of building its own.

| Rule | Status | Where |
|------|--------|-------|
| The code is six digits from `SecureRandom` (a million possible codes). | BUILT | `verification/VerificationService.java` |
| The code is **stored only as a hash**: HMAC-SHA-256 of the address and the code, under a random 256-bit key that exists only in the backend's memory. A copy of the database alone cannot reveal a code (a plain hash of six digits would be found in a moment). Codes are compared in constant time. The price: a restart, or another backend instance, makes the codes already sent useless (they are valid for 10 minutes anyway). | BUILT | `verification/CodeHasher.java`; proven by `VerificationServiceTest` (`theCodeIsStoredOnlyAsAHash`) |
| Valid for **10 minutes**, works **once**, and only the newest code of an address works. | BUILT | `verification/VerificationService.java` |
| **5 attempts** per code. The fifth wrong attempt ends the code, even for the right one. Parallel guesses are counted one at a time (the code's row is locked). | BUILT | `verification/VerificationService.java`, `verification/EmailVerificationRepository.java`; proven by `VerificationServiceTest` (`parallelGuessesNeverGetMoreThanFiveAttempts`) |
| At most **3 code mails per address in 10 minutes**, whichever case asks; the fourth is `429` with `Retry-After`. Parallel requests cannot pass the limit together (a database lock per address). So at most 15 guesses in 10 minutes for one address. | BUILT | `verification/VerificationService.java` |
| Code mails go through the configured SMTP server (`kommunfix.verification.mail.*`, the same as the case sender): MailDev locally, which keeps every mail and relays none. Unlike case deliveries they go to the reporter's own address, so `RecipientGuard` does not apply to them; it still guards every delivery to a municipality. The SMTP client waits at most 5 s per step and never logs the protocol. | BUILT | `verification/SmtpCodeMailer.java`, `verification/VerificationMailConfiguration.java`, `backend/src/main/resources/application.properties` |
| Neither the address nor the code is ever logged; errors never quote them. | BUILT | `verification/*`; proven by `VerificationServiceTest` (`neitherTheAddressNorTheCodeIsLogged`), `SmtpCodeMailerTest` |
| Code rows are deleted a day after they were sent. | BUILT | `verification/VerificationJobs.java` (hourly, only with `kommunfix.jobs.enabled`) |
| A real mail server that relays to the internet. Before that: SPF/DKIM for the sender domain, and a check that the address belongs to the person (the code does that) but is not used to send mail to strangers (the per-address limit, plus the case rate limit per client). | PLANNED | Deployment |

## Personal data (GDPR)

What KommunFix stores about a person, where it goes, and for how long. Nothing here is sent to the
AI except the image (with its metadata removed first).

| Data | Why | Stored where | Goes to | Kept for |
|------|-----|--------------|---------|----------|
| First and last name of the reporter | The municipality needs to know who reported, and may contact them. | `cases.reporter_first_name`, `reporter_last_name` | The municipality, in the case email ("Anmälare"). | A draft: until it is submitted, at most 24 hours (then deleted with the case). A submitted case: as long as the case (no deletion yet, see below). |
| Email address | To confirm that the reporter can be reached (the code), and for the municipality to answer. | `cases.reporter_email`; trimmed and in lower case in `email_verification.email` | The reporter (the code mail), the municipality (the case email). | As the name. The `email_verification` row: one day. |
| Phone (optional) | So the municipality can call. | `cases.reporter_phone` | The municipality. | As the name. |
| Address (optional) | So the municipality can answer by post or find the reporter. | `cases.reporter_address` | The municipality. | As the name. |
| When the address was confirmed | Proof that a code was confirmed before the case was sent. | `cases.reporter_verified_at` | Nowhere. | As the case. |
| The code | To confirm the address. | Only its hash, in `email_verification.code_hash`. | The reporter (the code mail). | One day (the row). |
| Photo, description, position | The case itself (they can identify a person). | `cases`, the image in Garage | The municipality; the image (without metadata) to the AI. | As the case; a draft's image is deleted with the draft. |

- **Never logged, never in an API response.** Log lines hold case ids and error types only.
- **The legal basis** is for the municipalities and the project owners to decide before real use;
  the demo only uses MailDev, so nothing leaves the computer.
- **Not built yet:** deleting or exporting a person's data on request, and deleting submitted
  cases after a set time. Both come after the presentation (owner: cases).
