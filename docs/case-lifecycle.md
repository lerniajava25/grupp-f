# Case lifecycle

Author: Lenson Gonzalez (@lenzxn)
Purpose: how a case moves from draft to delivered, what happens when delivery fails, and when a case is deleted.

Every item is marked **BUILT** (in the code now, with the file that does it) or **PLANNED** (designed, not built).
Every PLANNED row says where it is planned: **Block E** (case key and accounts), the **Delivery block**, **Deployment**, or the owner of that area.
Paths are relative to `backend/src/main/java/se/kommunfix/` unless they start with a top-level folder.
The API details are in [api-cases.md](api-cases.md).

## Principle: never a dead end

Every case always has a next step, **for the user and for us**.
The user should never have to wonder "did it arrive?", and no case should sit forgotten in the database.

## 1. Built today

### Statuses and allowed changes — BUILT

```
DRAFT ──submit──▶ SUBMITTED ──delivered──▶ SENT
                      │                     ▲
                      │ not delivered       │ delivered
                      ▼                     │
                 DELIVERY_FAILED ───────────┘
                   │      ▲
                   │      └── not delivered, attempts left (next one booked after a pause)
                   │
                   └── last attempt not delivered ──▶ NEEDS_ATTENTION
   (SUBMITTED ── every attempt started, none reported back ──▶ NEEDS_ATTENTION)
   (SUBMITTED / DELIVERY_FAILED ── no municipality, so no recipient ──▶ NEEDS_ATTENTION)
   (SUBMITTED / DELIVERY_FAILED ── permanent error, e.g. address rejected ──▶ NEEDS_ATTENTION)
                                   NEEDS_ATTENTION ── staff "send again" ──▶ SUBMITTED
```

Each failed delivery also stores a short reason code on the case (`cases.last_failure`, V11;
`FailureReason`), which staff see as "Senaste fel" ([api-cases.md](api-cases.md)). It is a code from
a fixed list, never an address or a mail server's reply.

| Status | Meaning |
|--------|---------|
| `DRAFT` | Created, not yet approved by the user. Deleted after 24 hours if never submitted. |
| `SUBMITTED` | Approved and stored ("received"); waiting for its first delivery attempt. |
| `SENT` | Delivered to the recipient. Final. |
| `DELIVERY_FAILED` | At least one attempt failed; the next automatic attempt is booked. Still "received" for the user. |
| `NEEDS_ATTENTION` | All automatic attempts failed, an attempt failed with a permanent error, or the case has no municipality to send it to. A person has to act. Never deleted automatically. |

All allowed changes are defined in one place. Any other change is refused with `409` and changes nothing.
`NEEDS_ATTENTION → SUBMITTED` is allowed, but only through staff "send again" (below): the reporter's submit accepts only a `DRAFT` (`Case.submit`), so a reporter can never send a case again.
Files: `cases/CaseStatus.java` (`canChangeTo`), `cases/Case.java` (`changeStatusTo`, `submit`, `resend`).

### Staff "send again" — BUILT

Staff see every `NEEDS_ATTENTION` case, oldest first, in `GET /api/staff/cases/needs-attention`, with the reason: `DELIVERY_GAVE_UP` or `NO_MUNICIPALITY`.
`POST /api/staff/cases/{id}/resend` makes the case `SUBMITTED`, due at once, with the full delivery schedule again (the attempt count starts over, D3); the background delivery then takes it as any submitted case.
A case without a municipality is refused with `409` and `reason: NO_MUNICIPALITY` (D4): it would only come straight back.
A case that does not need attention (also after a second click) is refused with `409` and its `currentStatus`.
Files: `cases/StaffCaseService.java`, `cases/StaffCaseController.java`, `cases/Case.java` (`resend`).

### History — BUILT

Every case gets one row when it is created and one for every status it gets, with the time.
Every failed attempt adds a `DELIVERY_FAILED` row, so every attempt is visible.
Rows are only added, never changed. `GET /api/cases/{id}/events` returns them oldest first.
Files: `cases/CaseEvent.java`, `backend/src/main/resources/db/migration/V2__create_case_events.sql`, `cases/CaseService.java` (`events`).

### The reporter confirms their email address before submit — BUILT

Every case is created with a reporter (first name, last name, email; phone and address optional).
A guest's case is submitted only after the reporter's address is confirmed:

```
DRAFT ──POST …/verification──▶ code mailed ──POST …/verification/confirm (right code)──▶ SUBMITTED
            (3 mails / 10 min per address)        (5 attempts, 10 minutes, once)
```

Confirming the right code marks the address as confirmed and submits the case in one transaction,
so it is never "confirmed but not submitted". A wrong, expired or used code changes nothing on the
case: it stays a `DRAFT`, and the user can ask for a new code. A draft that is never confirmed is
deleted after 24 hours, like every draft. `POST /api/cases/{id}/submit` is `403` until the address is
confirmed; login will later mark a logged-in user's verified address as confirmed when the case is
created, so their case submits directly. The rules of the code: [security.md](security.md#email-verification).
Files: `cases/CaseVerificationService.java`, `cases/CaseVerificationController.java`, `cases/CaseSubmissionService.java` (`verifyReporterAndSubmit`), `verification/VerificationService.java`.

### Submit only stores the case — BUILT

`POST /api/cases/{id}/submit` (or a confirmed code) approves the case and answers `200` with `SUBMITTED` at once. Nothing is sent in the request.
Pressing submit again is always safe: the answer is `200` (first time) or `409` (already submitted), never a second case.
Files: `cases/CaseSubmissionService.java`, `cases/CaseSubmissionController.java`.

### Delivery in the background, with automatic retries — BUILT

A scheduled job looks for due cases every 30 seconds and sends them.
A case gets **5 attempts** in total: the first one right after submit, then one after each pause of **1 min, 5 min, 30 min and 2 h** (about 2 h 36 min in all).
The pauses are one config list (`kommunfix.delivery.pauses`); with N pauses a case gets N + 1 attempts.
The user never has to act, and closing the tab does not matter.
Each case is addressed to its municipality's contact address from the registry (a placeholder under `kommunfix.example` for now).
Locally it is sent by **real email to the MailDev test mailbox** (see "Real email to a test mailbox" below); tests and a backend without `.env` use the **simulated** sender, where nothing leaves the server.

The sender is never called inside a database transaction:

1. **Claim** (one short transaction): the due cases are read with `FOR UPDATE SKIP LOCKED`; each attempt is counted (`attempts_started`) and the case is held for a 10-minute lease (`next_attempt_at`).
2. **Send** each claimed case, outside any transaction.
3. **Record** (one transaction per case): `SENT`; or `DELIVERY_FAILED` with the next attempt booked; or `NEEDS_ATTENTION`.

A case is sent once even with two backend instances: an instance skips rows another one has locked, and once claimed a case is not due until its lease ends.
One run claims a whole batch (at most `kommunfix.delivery.batch-size`, **5**) with the same lease and sends its cases one after another, so the lease must cover the whole batch: batch size × the sender's longest send (`CaseSender.maxSendTime()`, email: 60 s) must stay below the lease (5 × 60 s = 5 min < 10 min). The backend refuses to start otherwise.
Delivery is *at least once*: a case is never lost, but in rare cases the municipality can get it **twice**. Every attempt of a case carries the same `Message-ID` (`<case-<id>@kommunfix.example>`, and the case id in the text), so the recipient can spot a duplicate. A second mail can come in two ways:

1. **The backend stops after the mail server accepted the mail but before `SENT` is recorded.** The case is due again when its lease ends and is sent again.
2. **The mail server accepted the mail, but its reply did not reach us.** The deadline (60 s), a read timeout or a lost connection can hit after the end of the message was sent and before the server's "250 OK" arrived. The attempt then counts as failed, and the retry sends the mail again. No SMTP client can close this window: once the server has received the end of the message it may deliver it, whatever happens to the connection.

What cannot happen: a send that is still running in the background after we counted it as failed. At the deadline the backend **closes the connection to the mail server itself** (not only the sending thread), so not one more byte of the message goes out after it.
Attempts are counted when they **start**, so a case that crashes the backend while it is sent still runs out of attempts instead of looping forever.
`KOMMUNFIX_JOBS_ENABLED=false` switches the jobs off.
Files: `cases/CaseDeliveryService.java`, `cases/DeliveryPolicy.java`, `cases/DeliveryProperties.java`, `cases/CaseJobs.java`, `cases/CaseJobsConfiguration.java`, `cases/CaseRepository.java` (`findDueForDelivery`), `backend/src/main/resources/db/migration/V4__background_delivery.sql`; proven by `CaseSubmissionConcurrencyTest`.

### Undeliverable cases get their own status — BUILT

When the last attempt fails, the case becomes `NEEDS_ATTENTION` and the backend writes **one ERROR log line** with the case id only (`Case … needs attention: automatic delivery gave up`), for monitoring to alert on.
The same happens to a case whose attempts all started but never reported back.
A **permanent error** skips the remaining attempts: the attempt is recorded (`DELIVERY_FAILED`) and the case goes straight to `NEEDS_ATTENTION` with the line `Case … needs attention: delivery failed permanently`. Permanent means retrying cannot help: a 5xx SMTP reply to the recipient or the message, an address outside `kommunfix.example`, or a case image that is gone. Everything else (mail server down, timeout, 4xx reply, storage down, an unknown error) keeps the normal retries; when unsure, an error counts as temporary.
A case **without a municipality** (only possible for one created before migration V6 at a position in no municipality; the API refuses such positions now) has no recipient: it goes to `NEEDS_ATTENTION` when it is due, without an attempt, with the line `Case … needs attention: it has no municipality to send it to`.
Such a case is **never deleted automatically**.
Files: `cases/CaseDeliveryService.java` (`giveUp`), `notification/PermanentDeliveryFailureException.java`, `notification/EmailCaseSender.java` (`sorted`).

### Real email to a test mailbox — BUILT

How the sender is chosen, and how a municipality-specific channel (e-service, API) would be added
next to email: [municipality-channels.md](municipality-channels.md).

`kommunfix.notification.sender` (`NOTIFICATION_SENDER`) chooses the sender: `simulated` (the default in `application.properties`, and pinned in the test configuration) or `email` (the local default through `.env.example` and `docker-compose.yml`).
The email sender sends a plain-text email in Swedish (title, category, municipality, description, position with an OpenStreetMap link, report time, case id) with the stored JPEG attached (`arende-<id>.jpg`), `Message-ID: <case-<id>@kommunfix.example>` and `Auto-Submitted: auto-generated`.
It goes to **MailDev** (`docker-compose.yml`, web UI <http://localhost:1080>), which keeps mails in memory and never relays them.

Three layers keep every case away from a real municipality: the database refuses any contact address outside `kommunfix.example` (V3), the sender refuses any recipient or sender address outside it (`RecipientGuard`, a constant in code), and MailDev does not relay.

Every wait is limited (Jakarta Mail waits forever by default): connect 5 s, each server reply 5 s, each write 5 s, and a hard deadline of **60 s** for a whole send. The SMTP client gets its sockets from the backend's own socket factory (`SendSockets`), and at the deadline the backend closes the socket of that send: every read and write ends at once, whatever the sending thread is doing. The sending thread is also interrupted.
Worst case of one send: connect 5 s + 6 replies × 5 s (greeting, EHLO, MAIL FROM, RCPT TO, DATA, end of data; the reply to QUIT is not waited for) = 35 s; writing the message gets the rest, up to the 60 s deadline.
A send stopped at the deadline counts as a temporary failure. If the end of the message had already gone out, the server may still have taken it; the retry then carries the same Message-ID (see "at least once" above).
Only the case id and the exception type are logged; SMTP replies (which can quote the address) are never copied into a message or a log.
Files: `notification/EmailCaseSender.java`, `notification/SendSockets.java`, `notification/CaseEmail.java`, `notification/RecipientGuard.java`, `notification/EmailSenderProperties.java`, `notification/NotificationConfiguration.java`, `notification/NotificationProperties.java`; proven by `EmailCaseSenderTest`, `EmailCaseSenderSmtpStubTest` (real SMTP replies 550/451, a silent server, the deadline closing the connection), `SendSocketsTest` and `EmailDeliveryIntegrationTest` (MailDev in Testcontainers).

### Old drafts are deleted — BUILT

For an anonymous reporter a draft only lives between create and submit; it is never something to come back to.
A draft not submitted within **24 hours** is deleted, every hour, together with its history and its **image**:

- The image goes first, then the row, each draft in its own transaction. If the image cannot be deleted, the draft stays and the next run tries again (WARN log line with the case id and the error type). Deleting the row first could leave an image nothing points to.
- An image that another case also points to is kept (any image key is accepted on create, see [security.md](security.md)).
- A draft submitted at the same moment is kept.

Files: `cases/DraftCleanupService.java`, `cases/CleanupProperties.java`, `cases/CaseRepository.java` (`findExpiredDraftIds`), `storage/StorageService.java` (`delete`).

## 2. Known gaps

| Gap | Effect |
|-----|--------|
| **A `NEEDS_ATTENTION` case without a municipality cannot be moved on.** | Staff can see it, but "send again" is refused until it has a municipality, and choosing one is not built. Only possible for a case from before migration V6. |
| **Uploaded images that never became a case are never deleted.** | `POST /api/images/analyze` stores the image before a case exists. If no case is created, nothing points to the image and the draft clean-up cannot find it. |
| **Sent cases are kept forever.** | GDPR: keep personal data no longer than needed. Since V7 that includes the reporter's name, email, phone and address ([security.md](security.md#personal-data-gdpr)). |
| **A guest cannot submit without code mails.** | With `NOTIFICATION_SENDER=simulated` no code mail is sent, so a guest's case stays a draft and is deleted after 24 hours. Run with `email` and MailDev. |

## 3. Planned

| Change | What it means | Status | Planned in |
|--------|---------------|--------|------------|
| **Longer draft time for logged-in users** | A logged-in user may come back to a draft (`GET /api/me/cases`), so it can be kept longer than 24 hours. Not in Block E (D11). | PLANNED | Later block |
| **Sent cases are kept for a set time, then removed** | Removing a case also removes its history (`ON DELETE CASCADE` in V2 already does this) and its image. | PLANNED | Delivery block |
| **Email to real municipalities** | A real mail relay (TLS, credentials only in `.env`) and real contact addresses (a new, approved migration; and a code change to `RecipientGuard`). | PLANNED | Deployment, after the municipalities agree |
| **Orphan images are deleted** | A bucket sweep or a Garage lifecycle rule for uploaded images that never became a case. | PLANNED | Storage owner (AI / integration / CI/CD area) |
| **A metric for cases needing attention** | A gauge monitoring can read, in addition to the ERROR log line. Needs actuator exposure (a security configuration change). | PLANNED | Deployment |

## 4. The three kinds of stuck case

| Kind of stuck case | Whose responsibility | Right handling |
|--------------------|----------------------|----------------|
| **Draft never approved** — the user started a report and left. | The **user's** choice. Not an error. | Deleted with its image after 24 hours. No one is alerted. BUILT. |
| **Delivery failed for now** — mail server down, network error. | **Ours.** The user did everything right. | Retried automatically in the background. The user sees "received" the whole time. BUILT. |
| **Can never be delivered** — wrong address, rejected by the recipient, all retries used. | **Ours, by a person.** A machine cannot fix it. | Own status (`NEEDS_ATTENTION`) and an error log line for monitoring; a permanent error skips the remaining retries: BUILT. Staff list with "send again": BUILT. Never deleted without a person deciding. |

## 5. Decisions

| Decision | Outcome |
|----------|---------|
| How long an unapproved draft is kept | **24 hours** for anonymous reporters (decided 2026-12-09). Longer limits for logged-in users are not in Block E (D11). |
| How many automatic retries, and over how long | **5 attempts**, pauses 1 min, 5 min, 30 min, 2 h (decided 2026-12-09). |
| What happens on a permanent delivery error (SMTP 5xx to the recipient or the message, an invalid message, a missing image, an address outside the test domain) | **Straight to `NEEDS_ATTENTION`**, without the remaining retries; the failed attempt stays in the history (decided 2026-12-13). Every other error keeps the normal retries. |
| Whether the manual 3-attempt limit stays once retries are automatic | **Removed**, together with `POST /api/cases/{id}/retry` (decided 2026-12-09). |
| How long a sent case is kept | Open: e.g. 6 or 12 months; may depend on what the municipalities need. |
| Who counts as staff, and how they log in | Open: comes with login (Block E). |
