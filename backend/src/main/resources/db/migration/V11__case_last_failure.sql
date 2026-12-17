-- Why a case's last delivery failed, for the staff list ("Senaste fel"): a short reason code from
-- se.kommunfix.cases.FailureReason, e.g. RECIPIENT_REJECTED. NULL for a case that has not failed,
-- that was sent, or that failed before V11.
-- The CHECK lets only an upper-case code in: never an address, a name or a mail server's reply
-- (GDPR: no personal data here). The codes themselves are not listed, so a new code needs no
-- migration.
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).
ALTER TABLE cases
    ADD COLUMN last_failure varchar(32);

ALTER TABLE cases
    ADD CONSTRAINT cases_last_failure_code
        CHECK (last_failure IS NULL OR last_failure ~ '^[A-Z][A-Z_]{1,31}$');
