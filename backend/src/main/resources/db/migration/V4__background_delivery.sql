-- Background delivery (se.kommunfix.cases.CaseDeliveryService): every case gets an attempt counter
-- and a due time, and the status NEEDS_ATTENTION is added (docs/case-lifecycle.md).
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).

-- attempts_started: delivery attempts begun. Counted when an attempt starts, not when it ends, so a
--   case whose sending crashes the backend still runs out of attempts instead of looping forever.
--   (The history counts the attempts that finished.)
-- next_attempt_at: when the case is due for its next attempt; NULL when it is not waiting.
ALTER TABLE cases
    ADD COLUMN attempts_started integer NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at  timestamptz;

ALTER TABLE cases
    ADD CONSTRAINT cases_attempts_started_range CHECK (attempts_started >= 0),
    -- Only a case waiting for delivery may have a due time. One direction only: a waiting case
    -- without one is still picked up (the job treats NULL as "due now").
    ADD CONSTRAINT cases_next_attempt_only_while_delivering
        CHECK (next_attempt_at IS NULL OR status IN ('SUBMITTED', 'DELIVERY_FAILED'));

-- The same constraint names as V1 and V2, with NEEDS_ATTENTION added.
ALTER TABLE cases
    DROP CONSTRAINT cases_status_valid,
    ADD CONSTRAINT cases_status_valid
        CHECK (status IN ('DRAFT', 'SUBMITTED', 'SENT', 'DELIVERY_FAILED', 'NEEDS_ATTENTION'));

ALTER TABLE case_events
    DROP CONSTRAINT case_events_status_valid,
    ADD CONSTRAINT case_events_status_valid
        CHECK (status IN ('DRAFT', 'SUBMITTED', 'SENT', 'DELIVERY_FAILED', 'NEEDS_ATTENTION'));

-- Cases from before V4: count the attempts their history already shows. Cases still waiting for
-- delivery (also those that used up the old manual retries) become due now and get the attempts
-- that remain.
UPDATE cases c
SET attempts_started = (SELECT count(*)
                        FROM case_events e
                        WHERE e.case_id = c.id
                          AND e.status IN ('SENT', 'DELIVERY_FAILED'));

UPDATE cases SET next_attempt_at = now() WHERE status IN ('SUBMITTED', 'DELIVERY_FAILED');

-- The two background jobs' questions, each answered without reading the whole table.
CREATE INDEX cases_delivery_due_idx ON cases (next_attempt_at)
    WHERE status IN ('SUBMITTED', 'DELIVERY_FAILED');
CREATE INDEX cases_draft_age_idx ON cases (created_at) WHERE status = 'DRAFT';
