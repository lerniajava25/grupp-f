# Municipality channels

How a submitted case reaches its municipality today, and how a municipality that wants its cases
some other way (its own e-service, an API) would be added. Everything marked **PLANNED** is a
design, not code. Paths are relative to `backend/src/main/java/se/kommunfix/`.

## 1. How delivery works today — BUILT

```
submit ──▶ SUBMITTED ──background job──▶ CaseMessages.of(case) ──▶ CaseSender.send(message)
                                              │                         │
                              recipient = the municipality's      simulated: nothing is sent
                              contactEmail from the registry,     email: RecipientGuard ──▶ SMTP (MailDev)
                              or Trafikverket (state road)
```

- **One interface.** `notification/CaseSender.java` has one method, `send(CaseMessage)`. It either
  delivers or throws. `PermanentDeliveryFailureException` means retrying cannot help (the case goes
  to `NEEDS_ATTENTION`); any other exception keeps the normal retries
  ([case-lifecycle.md](case-lifecycle.md)). The case package only knows this interface.
- **One message.** `notification/CaseMessage.java` holds what a municipality gets: the
  recipient's address and name, the municipality's name, title, category, description, position,
  image key, time, the reporter (`CaseReporter`), and for a road case the road's owner and number. It is built by `cases/CaseMessages.java`. `toString()` shows the
  case id only.
- **One sender for every municipality.** `kommunfix.notification.sender` (`NOTIFICATION_SENDER`)
  chooses the implementation for the whole backend:
  - `simulated` (`SimulatedCaseSender`): nothing is sent, one log line with the case id. Tests use
    it.
  - `email` (`EmailCaseSender`): a plain-text email with the image attached, to the municipality's
    `contactEmail` from the registry (`municipality/Municipality.java`, migrations V3 and V5).
- **Nothing reaches a real municipality.** Every `contactEmail` is a placeholder under
  `kommunfix.example`, enforced twice: the database CHECK `municipalities_contact_email_placeholder`
  (V3) and `notification/RecipientGuard.java` in the email sender, which refuses any other address
  as a permanent error. Locally the SMTP server is **MailDev** (`docker-compose.yml`), which keeps
  every mail and relays none; `EmailDeliveryIntegrationTest` reads the mail back from a real MailDev.
- **Road cases on state roads go to Trafikverket.** For a road category with a state road within
  25 m, the recipient is `trafikverket@kommunfix.example` instead of the municipality
  (`Case.getRecipientAddress`, decided when the case is created). It is the same email sender and
  the same `RecipientGuard`. Rules and data: [api-road-owners.md](api-road-owners.md).
- **Code mails are separate.** The reporter's verification code (`verification/`) goes to the
  reporter's own address through the same SMTP server, not through `CaseSender`, and
  `RecipientGuard` does not apply to it ([security.md](security.md#email-verification)).

## 2. A channel per municipality — PLANNED

Some municipalities may want cases in their own e-service or through an API instead of by email.
The plan keeps the delivery, the retries and the statuses exactly as they are, and only adds
**more `CaseSender` implementations, chosen per municipality**, with email as the default.

```
CaseDeliveryService ──▶ RoutingCaseSender ──▶ the municipality's channel?
                                               ├── none (default) ──▶ EmailCaseSender
                                               ├── E_SERVICE      ──▶ EServiceCaseSender
                                               └── API            ──▶ ApiCaseSender
```

| Step | What | Where |
|------|------|-------|
| 1. Store the choice | A new migration adds the channel to `municipalities` (e.g. `delivery_channel varchar(16) NOT NULL DEFAULT 'EMAIL'` with a CHECK of the allowed values) and whatever settings a channel needs that are not secret (an endpoint URL, a form id). Secrets (API keys) never go in the database: they live in `.env` and are looked up by municipality code. | `backend/src/main/resources/db/migration/V9+` (V8 is road owners; number per AGENTS.md), `municipality/Municipality.java` |
| 2. Carry it in the message | `CaseMessage` gets the municipality code and its channel, so `notification` still never needs the case or municipality classes. | `cases/CaseMessages.java`, `notification/CaseMessage.java` |
| 3. One sender per channel | Each channel is a `CaseSender`: `send` delivers or throws, and sorts its errors the same way as email (a 4xx/5xx answer that retrying cannot fix is `PermanentDeliveryFailureException`, a timeout or a 5xx from an overloaded service is temporary). `maxSendTime()` covers its timeouts, so the lease check at startup still holds. | `notification/` |
| 4. Route | A `RoutingCaseSender` is the one `CaseSender` bean: it picks the sender by the message's channel and falls back to email. Its `maxSendTime()` is the largest of its senders'. `CaseDeliveryService` does not change. | `notification/NotificationConfiguration.java` |
| 5. Guard | Every channel gets its own guard like `RecipientGuard`: only test endpoints until a municipality has agreed, as a constant in code, not a setting. In tests a stub server plays the e-service, as MailDev plays the mail server. | `notification/` |

**Email stays the default.** A municipality without a channel of its own, or whose channel is
switched off, gets email to its `contactEmail` as today. Delivery stays *at least once*, so an
e-service or API must accept the same case twice, or recognise it by the case id (email does this
with a fixed `Message-ID`).

## 3. Reporter requirements per municipality — PLANNED

Today every case needs the same reporter details: first name, last name and a confirmed email,
with phone and address optional ([api-cases.md](api-cases.md)). A municipality's channel may need
more, or less:

- an e-service may require a phone number or a postal address, or a personal identity number
  (which would need BankID and its own GDPR assessment, not just a field);
- a municipality may accept anonymous reports for some categories.

If that happens, the requirements belong to the municipality in the registry, next to its
channel, and the backend checks them when the case is created (the position decides the
municipality first, so the API can name the missing fields with the usual `400 Ogiltigt ärende`).
The frontend would read them from the municipality lookup and show the right fields. Nothing
about this is built: until then the rules in `cases/ReporterRequest.java` apply to every
municipality.
