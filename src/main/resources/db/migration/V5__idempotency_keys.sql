-- One row per payment request, so a repeated request gets the first reply and moves no more money.
CREATE TABLE idempotency_keys (
    subject          TEXT        NOT NULL,    -- user ID from the login token
    idempotency_key  TEXT        NOT NULL,
    request_hash     TEXT        NOT NULL,    -- fingerprint of what was asked
    response_status  SMALLINT,
    response_body    JSONB,
    journal_entry_id UUID        REFERENCES journal_entries (id),    -- empty when refused
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- Keys belong to one user, so two users may use the same key.
    PRIMARY KEY (subject, idempotency_key)
);

-- No DELETE: a forgotten key would let a late retry pay twice.
GRANT SELECT, INSERT, UPDATE (response_status, response_body, journal_entry_id)
    ON idempotency_keys TO ledger_app;
