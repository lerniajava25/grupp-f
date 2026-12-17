-- Accounts (se.kommunfix.user). Email is stored lower-case (the application normalises it; the check
-- makes sure). password_hash is Spring Security's {bcrypt}... form (68 chars; 100 leaves room for a
-- later {argon2}). role: CITIZEN through registration, STAFF only from configuration at startup.
-- failed_logins / locked_until: the lockout after repeated failed logins (docs/security.md).
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).
CREATE TABLE users (
    id            uuid         NOT NULL,
    email         varchar(254) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role          varchar(16)  NOT NULL,
    failed_logins integer      NOT NULL DEFAULT 0,
    locked_until  timestamptz,
    created_at    timestamptz  NOT NULL,
    CONSTRAINT users_pkey PRIMARY KEY (id),
    CONSTRAINT users_email_key UNIQUE (email),
    CONSTRAINT users_email_lower CHECK (email = lower(email)),
    CONSTRAINT users_role_valid CHECK (role IN ('CITIZEN', 'STAFF')),
    CONSTRAINT users_failed_logins_range CHECK (failed_logins >= 0)
);
