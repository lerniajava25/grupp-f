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
```

| Status | Meaning |
|--------|---------|
| `DRAFT` | Created, not yet approved by the user. Deleted after 24 hours if never submitted. |
| `SUBMITTED` | Approved and stored ("received"); waiting for its first delivery attempt. |
| `SENT` | Delivered to the recipient. Final. |
| `DELIVERY_FAILED` | At least one attempt failed; the next automatic attempt is booked. Still "received" for the user. |
| `NEEDS_ATTENTION` | All automatic attempts failed, or the case has no municipality to send it to. A person has to act. Never deleted automatically. |

All allowed changes are defined in one place. Any other change is refused with `409` and changes nothing.
`NEEDS_ATTENTION` has no way out yet: staff "send again" (`NEEDS_ATTENTION → SUBMITTED`) comes with Block E.
Files: `cases/CaseStatus.java` (`canChangeTo`), `cases/Case.java` (`changeStatusTo`).

### History — BUILT

Every case gets one row when it is created and one for every status it gets, with the time.
Every failed attempt adds a `DELIVERY_FAILED` row, so every attempt is visible.
Rows are only added, never changed. `GET /api/cases/{id}/events` returns them oldest first.
Files: `cases/CaseEvent.java`, `backend/src/main/resources/db/migration/V2__create_case_events.sql`, `cases/CaseService.java` (`events`).

### Submit only stores the case — BUILT

`POST /api/cases/{id}/submit` approves the case and answers `200` with `SUBMITTED` at once. Nothing is sent in the request.
Pressing submit again is always safe: the answer is `200` (first time) or `409` (already submitted), never a second case.
Files: `cases/CaseSubmissionService.java`, `cases/CaseSubmissionController.java`.

### Delivery in the background, with automatic retries — BUILT

A scheduled job looks for due cases every 30 seconds and sends them.
A case gets **5 attempts** in total: the first one right after submit, then one after each pause of **1 min, 5 min, 30 min and 2 h** (about 2 h 36 min in all).
The pauses are one config list (`kommunfix.delivery.pauses`); with N pauses a case gets N + 1 attempts.
The user never has to act, and closing the tab does not matter.
Each case is addressed to its municipality's contact address from the registry (a placeholder for now); the sender is still **simulated**: nothing leaves the server.

The sender is never called inside a database transaction:

1. **Claim** (one short transaction): the due cases are read with `FOR UPDATE SKIP LOCKED`; each attempt is counted (`attempts_started`) and the case is held for a 10-minute lease (`next_attempt_at`).
2. **Send** each claimed case, outside any transaction.
3. **Record** (one transaction per case): `SENT`; or `DELIVERY_FAILED` with the next attempt booked; or `NEEDS_ATTENTION`.

A case is sent once even with two backend instances: an instance skips rows another one has locked, and once claimed a case is not due until its lease ends.
Delivery is *at least once*: if the backend stops after sending but before recording, the case is sent again when its lease ends. The message carries the case id, so the recipient can spot a duplicate.
Attempts are counted when they **start**, so a case that crashes the backend while it is sent still runs out of attempts instead of looping forever.
`KOMMUNFIX_JOBS_ENABLED=false` switches the jobs off.
Files: `cases/CaseDeliveryService.java`, `cases/DeliveryPolicy.java`, `cases/DeliveryProperties.java`, `cases/CaseJobs.java`, `cases/CaseJobsConfiguration.java`, `cases/CaseRepository.java` (`findDueForDelivery`), `backend/src/main/resources/db/migration/V4__background_delivery.sql`; proven by `CaseSubmissionConcurrencyTest`.

### Undeliverable cases get their own status — BUILT

When the last attempt fails, the case becomes `NEEDS_ATTENTION` and the backend writes **one ERROR log line** with the case id only (`Case … needs attention: automatic delivery gave up`), for monitoring to alert on.
The same happens to a case whose attempts all started but never reported back.
A case **without a municipality** (only possible for one created before migration V6 at a position in no municipality; the API refuses such positions now) has no recipient: it goes to `NEEDS_ATTENTION` when it is due, without an attempt, with the line `Case … needs attention: it has no municipality to send it to`.
Such a case is **never deleted automatically**.
Files: `cases/CaseDeliveryService.java` (`giveUp`).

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
| **A `NEEDS_ATTENTION` case can only be fixed by a developer.** | Until the staff list (Block E), the ERROR log line is the only signal, and moving the case on needs database access. A known, temporary dead end. |
| **Uploaded images that never became a case are never deleted.** | `POST /api/images/analyze` stores the image before a case exists. If no case is created, nothing points to the image and the draft clean-up cannot find it. |
| **Sent cases are kept forever.** | GDPR: keep personal data no longer than needed. |

## 3. Planned

| Change | What it means | Status | Planned in |
|--------|---------------|--------|------------|
| **Staff list with "send again"** | `NEEDS_ATTENTION` cases appear in a protected list for staff with a "send again" button (`NEEDS_ATTENTION → SUBMITTED`). | PLANNED | Block E |
| **Longer draft time for logged-in users** | A logged-in user may come back to a draft, so it can be kept longer than 24 hours. | PLANNED | Block E |
| **Sent cases are kept for a set time, then removed** | Removing a case also removes its history (`ON DELETE CASCADE` in V2 already does this) and its image. | PLANNED | Delivery block |
| **Real email only to a test mailbox in development** | A real email sender will be a second `CaseSender`, with a timeout far below the 10-minute lease and a Message-ID made from the case id. Outside production it always sends to a test mailbox, never to a real municipality. | PLANNED | Delivery block (next step) |
| **Permanent errors skip the retries** | An error that retrying cannot fix (an address that does not exist) goes straight to `NEEDS_ATTENTION` (`SUBMITTED → NEEDS_ATTENTION` is already allowed). | PLANNED | Delivery block (with real email) |
| **Orphan images are deleted** | A bucket sweep or a Garage lifecycle rule for uploaded images that never became a case. | PLANNED | Storage owner (AI / integration / CI/CD area) |
| **A metric for cases needing attention** | A gauge monitoring can read, in addition to the ERROR log line. Needs actuator exposure (a security configuration change). | PLANNED | Deployment |

## 4. The three kinds of stuck case

| Kind of stuck case | Whose responsibility | Right handling |
|--------------------|----------------------|----------------|
| **Draft never approved** — the user started a report and left. | The **user's** choice. Not an error. | Deleted with its image after 24 hours. No one is alerted. BUILT. |
| **Delivery failed for now** — mail server down, network error. | **Ours.** The user did everything right. | Retried automatically in the background. The user sees "received" the whole time. BUILT. |
| **Can never be delivered** — wrong address, rejected by the recipient, all retries used. | **Ours, by a person.** A machine cannot fix it. | Own status (`NEEDS_ATTENTION`) and an error log line for monitoring: BUILT. Staff list with "send again": PLANNED (Block E). Never deleted without a person deciding. |

## 5. Decisions

| Decision | Outcome |
|----------|---------|
| How long an unapproved draft is kept | **24 hours** for anonymous reporters (decided 2026-12-09). Longer limits for logged-in users come with Block E. |
| How many automatic retries, and over how long | **5 attempts**, pauses 1 min, 5 min, 30 min, 2 h (decided 2026-12-09). |
| Whether the manual 3-attempt limit stays once retries are automatic | **Removed**, together with `POST /api/cases/{id}/retry` (decided 2026-12-09). |
| How long a sent case is kept | Open: e.g. 6 or 12 months; may depend on what the municipalities need. |
| Who counts as staff, and how they log in | Open: comes with login (Block E). |
