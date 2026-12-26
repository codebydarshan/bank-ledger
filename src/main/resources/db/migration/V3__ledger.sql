-- One row per event that moves money.
CREATE TABLE journal_entries (
    id          UUID        PRIMARY KEY,
    type        TEXT        NOT NULL,
    line_count  SMALLINT    NOT NULL,
    description TEXT,
    created_by  TEXT        NOT NULL,    -- user ID from the login token
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT journal_entries_type_valid         CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER')),
    CONSTRAINT journal_entries_line_count_minimum CHECK (line_count >= 2),
    CONSTRAINT journal_entries_description_length CHECK (char_length(description) <= 140)
);

-- The lines of each event. A CREDIT raises a customer's balance and a DEBIT lowers it.
CREATE TABLE ledger_entries (
    id                  BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_entry_id    UUID        NOT NULL REFERENCES journal_entries (id),
    account_id          UUID        NOT NULL REFERENCES accounts (id),
    direction           TEXT        NOT NULL,
    amount_cents        BIGINT      NOT NULL,
    balance_after_cents BIGINT,          -- empty for the settlement account
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ledger_entries_direction_valid CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ledger_entries_amount_positive CHECK (amount_cents > 0)
);

CREATE INDEX ledger_entries_account_history ON ledger_entries (account_id, id DESC);
CREATE INDEX ledger_entries_journal_entry ON ledger_entries (journal_entry_id);

-- Rule 1: an entry must balance and have exactly line_count lines.
CREATE FUNCTION check_journal_entry() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    entry_id       UUID;
    expected_lines INTEGER;
    actual_lines   INTEGER;
    debits         NUMERIC;
    credits        NUMERIC;
BEGIN
    IF TG_TABLE_NAME = 'journal_entries' THEN
        entry_id := NEW.id;
    ELSE
        entry_id := NEW.journal_entry_id;
    END IF;

    SELECT line_count INTO expected_lines FROM journal_entries WHERE id = entry_id;

    SELECT count(*),
           coalesce(sum(amount_cents) FILTER (WHERE direction = 'DEBIT'), 0),
           coalesce(sum(amount_cents) FILTER (WHERE direction = 'CREDIT'), 0)
      INTO actual_lines, debits, credits
      FROM ledger_entries
     WHERE journal_entry_id = entry_id;

    IF actual_lines <> expected_lines THEN
        RAISE EXCEPTION 'journal entry % has % lines, expected %', entry_id, actual_lines, expected_lines
            USING ERRCODE = 'check_violation';
    END IF;
    IF debits <> credits THEN
        RAISE EXCEPTION 'journal entry % is unbalanced', entry_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

-- DEFERRED means the check waits for commit, when all lines are in place.
-- It is on both tables, because an entry with no lines never touches ledger_entries.
CREATE CONSTRAINT TRIGGER journal_entries_balanced
    AFTER INSERT ON journal_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_entry();

CREATE CONSTRAINT TRIGGER ledger_entries_balanced
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_entry();

-- Rule 2: history can be added to, but never changed.
CREATE FUNCTION refuse_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is not allowed on %: history cannot be changed', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER journal_entries_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON journal_entries
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER ledger_entries_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

GRANT SELECT, INSERT ON journal_entries, ledger_entries TO ledger_app;
