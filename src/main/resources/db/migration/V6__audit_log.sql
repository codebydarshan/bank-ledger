-- One row for each account opened and each payment made or refused.
CREATE TABLE audit_log (
    id             BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_subject  TEXT        NOT NULL,    -- user ID from the login token
    actor_role     TEXT        NOT NULL,
    action         TEXT        NOT NULL,
    target_type    TEXT        NOT NULL,
    target_id      TEXT        NOT NULL,
    outcome        TEXT        NOT NULL,
    reason_code    TEXT,                    -- why it was refused
    correlation_id UUID        NOT NULL,    -- finds the same request in the application log
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT audit_log_outcome_valid CHECK (outcome IN ('SUCCESS', 'REJECTED')),
    CONSTRAINT audit_log_reason_only_when_rejected
        CHECK ((outcome = 'REJECTED') = (reason_code IS NOT NULL))
);

-- Same protection as the ledger: rows can be added, but never changed or removed.
CREATE TRIGGER audit_log_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

GRANT SELECT, INSERT ON audit_log TO ledger_app;
