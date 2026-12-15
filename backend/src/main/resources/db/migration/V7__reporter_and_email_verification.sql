-- The reporter of a case (se.kommunfix.cases.Reporter) and email verification codes
-- (se.kommunfix.verification). Personal data: see docs/security.md, "Personal data (GDPR)".
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).

-- Every case created through the API has a reporter with first name, last name and email; phone
-- and address are optional. The columns stay nullable only for cases from before this migration,
-- which have no reporter. The CHECKs keep a reporter whole: all three required fields or none, and
-- nothing else of a reporter without them. reporter_verified_at is when the email address was
-- confirmed (a code, or later a logged-in user); a case is submitted only with it set.
ALTER TABLE cases ADD COLUMN reporter_first_name varchar(100);
ALTER TABLE cases ADD COLUMN reporter_last_name varchar(100);
ALTER TABLE cases ADD COLUMN reporter_email varchar(254);
ALTER TABLE cases ADD COLUMN reporter_phone varchar(30);
ALTER TABLE cases ADD COLUMN reporter_address varchar(200);
ALTER TABLE cases ADD COLUMN reporter_verified_at timestamptz;
ALTER TABLE cases
    ADD CONSTRAINT cases_reporter_whole CHECK (
        (reporter_first_name IS NULL AND reporter_last_name IS NULL AND reporter_email IS NULL)
        OR (reporter_first_name IS NOT NULL AND reporter_last_name IS NOT NULL
            AND reporter_email IS NOT NULL));
ALTER TABLE cases
    ADD CONSTRAINT cases_reporter_details_need_reporter CHECK (
        reporter_email IS NOT NULL
        OR (reporter_phone IS NULL AND reporter_address IS NULL AND reporter_verified_at IS NULL));

-- One row per code mail. The code itself is never stored, only its HMAC-SHA-256 (32 bytes) under a
-- key that lives in the backend's memory only. email is trimmed and in lower case. A row is
-- deleted a day after it was created (VerificationService.deleteOldCodes). seq orders the rows of
-- an address by when they were written, also when two have the same created_at.
CREATE TABLE email_verification (
    id              uuid         NOT NULL,
    seq             bigint       GENERATED ALWAYS AS IDENTITY,
    email           varchar(254) NOT NULL,
    code_hash       bytea        NOT NULL,
    created_at      timestamptz  NOT NULL,
    expires_at      timestamptz  NOT NULL,
    failed_attempts integer      NOT NULL DEFAULT 0,
    verified_at     timestamptz,
    CONSTRAINT email_verification_pkey PRIMARY KEY (id),
    CONSTRAINT email_verification_hash_length CHECK (octet_length(code_hash) = 32),
    CONSTRAINT email_verification_attempts_range CHECK (failed_attempts BETWEEN 0 AND 5),
    CONSTRAINT email_verification_expires_after_created CHECK (expires_at > created_at)
);
-- The newest code of an address, and the code mails of an address in the last ten minutes.
CREATE INDEX email_verification_email_seq_idx ON email_verification (email, seq);
CREATE INDEX email_verification_email_created_idx ON email_verification (email, created_at);
-- The daily clean-up.
CREATE INDEX email_verification_created_idx ON email_verification (created_at);
