-- Who may open a case (docs/security.md §4): an owning account (owner_id) or the holder of the case
-- key, of which only the SHA-256 (32 bytes) is stored. A case has at most one of the two. Cases from
-- before V10 have neither: they are still delivered, but no one can open them through the API.
-- The foreign key has no ON DELETE rule on purpose: account deletion decides that in its own
-- migration.
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).
ALTER TABLE cases
    ADD COLUMN owner_id uuid,
    ADD COLUMN key_hash bytea;

ALTER TABLE cases
    ADD CONSTRAINT cases_owner_fkey FOREIGN KEY (owner_id) REFERENCES users (id),
    ADD CONSTRAINT cases_key_hash_length CHECK (key_hash IS NULL OR octet_length(key_hash) = 32),
    ADD CONSTRAINT cases_owner_or_key CHECK (owner_id IS NULL OR key_hash IS NULL);

-- GET /api/me/cases and the staff list, each without reading the whole table.
CREATE INDEX cases_owner_idx ON cases (owner_id, created_at DESC) WHERE owner_id IS NOT NULL;
CREATE INDEX cases_needs_attention_idx ON cases (created_at) WHERE status = 'NEEDS_ATTENTION';
