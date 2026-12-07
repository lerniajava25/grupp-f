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
                      │
                      └──not delivered──▶ DELIVERY_FAILED ──retry, delivered──▶ SENT
                                               ▲      │
                                               └──────┘ retry, not delivered
```

| Status | Meaning |
|--------|---------|
| `DRAFT` | Created, not yet approved by the user. |
| `SUBMITTED` | Approved; delivery is starting. Lasts only for the moment of sending. |
| `SENT` | Delivered to the recipient. Final. |
| `DELIVERY_FAILED` | The delivery failed. Can be retried. |

All allowed changes are defined in one place. Any other change is refused with `409` and changes nothing.
Files: `cases/CaseStatus.java` (`canChangeTo`), `cases/Case.java` (`changeStatusTo`).

### History — BUILT

Every case gets one row when it is created and one for every status it gets, with the time.
A failed retry adds another `DELIVERY_FAILED` row, so every attempt is visible.
Rows are only added, never changed. `GET /api/cases/{id}/events` returns them oldest first.
Files: `cases/CaseEvent.java`, `backend/src/main/resources/db/migration/V2__create_case_events.sql`, `cases/CaseService.java` (`events`).

### Delivery in the same request — BUILT

`POST /api/cases/{id}/submit` approves the case and sends it before the response returns.
The response already says `SENT` or `DELIVERY_FAILED`.
The recipient is **simulated**: nothing leaves the server, and the log gets only the case id and a placeholder address.
Files: `cases/CaseSubmissionService.java`, `notification/CaseSender.java`, `notification/SimulatedCaseSender.java`.

### Manual retry, at most 3 attempts — BUILT

`POST /api/cases/{id}/retry` sends a `DELIVERY_FAILED` case again.
A case gets at most **3 attempts** in total (the submit plus two retries), counted from the history.
A fourth try gives `409 Inga fler leveransförsök`, and the case stays `DELIVERY_FAILED`.
Files: `cases/Case.java` (`MAX_DELIVERY_ATTEMPTS`, `checkRetryAllowed`), `cases/DeliveryAttemptsExhaustedException.java`.

## 2. Known gaps

| Gap | Effect |
|-----|--------|
| **After 3 failed attempts the case is stuck.** | It stays `DELIVERY_FAILED` forever. No one is told, and nothing can move it on. A dead end. |
| **A retry depends on the page remembering the case.** | There is no list of "my cases". If the user closes the tab, the id is gone and the case can never be retried. |
| **Nothing is ever deleted.** | Abandoned drafts, their images, and old sent cases stay forever (GDPR: keep personal data no longer than needed). |

## 3. Planned

| Change | What it means | Status | Planned in |
|--------|---------------|--------|------------|
| **Delivery in the background, with automatic retries** | Submit only stores the case and answers "received". A background worker sends it and retries by itself with growing pauses. The user never has to press retry, and closing the tab does not matter. This also removes the "send inside the transaction" risk ([api-cases.md](api-cases.md#limitations)). | PLANNED | Delivery block |
| **Undeliverable cases go to a person** | When the automatic retries run out, the case gets its own status (for example `NEEDS_ATTENTION`; needs a new migration). It appears in a protected list for staff with a "send again" button, and the backend writes one error log line (case id only) that monitoring can alert on. Such a case is **never silently deleted**. | PLANNED | Delivery block |
| **Old drafts are deleted** | A draft that was never approved is deleted after a set time, **together with its image** in storage. | PLANNED | Delivery block |
| **Sent cases are kept for a set time, then removed** | Removing a case also removes its history (`ON DELETE CASCADE` in V2 already does this) and its image. | PLANNED | Delivery block |
| **Real email only to a test mailbox in development** | A real email sender will be a second `CaseSender`. Outside production it always sends to a test mailbox, never to a real municipality. | PLANNED | Delivery block |

## 4. The three kinds of stuck case

| Kind of stuck case | Whose responsibility | Right handling |
|--------------------|----------------------|----------------|
| **Draft never approved** — the user started a report and left. | The **user's** choice. Not an error. | Keep it for a set time so they can come back; then delete it and its image automatically. No one is alerted. |
| **Delivery failed for now** — mail server down, network error. | **Ours.** The user did everything right. | Retry automatically in the background. The user sees "received" the whole time. |
| **Can never be delivered** — wrong address, rejected by the recipient, all retries used. | **Ours, by a person.** A machine cannot fix it. | Own status, staff list with "send again", error log line for monitoring. Never deleted without a person deciding. |

## 5. Open decisions

| Decision | Options to discuss |
|----------|--------------------|
| How long an unapproved draft is kept | e.g. 24 hours, 7 days or 30 days |
| How long a sent case is kept | e.g. 6 or 12 months; may depend on what the municipalities need |
| How many automatic retries, and over how long | e.g. 5 attempts over 24 hours, with growing pauses |
| Whether the manual 3-attempt limit stays once retries are automatic | Keep it for staff "send again", or replace it |
| Who counts as staff, and how they log in | Comes with login |
