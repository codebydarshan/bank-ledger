-- Rule 1: a new account starts at 0, so money can only arrive through the ledger.
CREATE FUNCTION refuse_opening_balance() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'a new account must start with a balance of 0'
        USING ERRCODE = 'check_violation';
END;
$$;

CREATE TRIGGER accounts_start_at_zero
    AFTER INSERT ON accounts
    FOR EACH ROW WHEN (NEW.balance_cents <> 0)
    EXECUTE FUNCTION refuse_opening_balance();

-- Rule 2: an account appears only once in each entry.
ALTER TABLE ledger_entries
    ADD CONSTRAINT ledger_entries_account_once UNIQUE (journal_entry_id, account_id);

-- Rule 3: a customer line stores the balance after it, never below 0.
-- A settlement line leaves it empty, because that balance is always calculated.
ALTER TABLE ledger_entries
    ADD CONSTRAINT ledger_entries_balance_after_not_negative CHECK (balance_after_cents >= 0);

CREATE FUNCTION check_balance_after() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    account_kind TEXT;
BEGIN
    SELECT kind INTO account_kind FROM accounts WHERE id = NEW.account_id;

    IF account_kind = 'CUSTOMER' AND NEW.balance_after_cents IS NULL THEN
        RAISE EXCEPTION 'a customer line needs balance_after_cents'
            USING ERRCODE = 'check_violation';
    END IF;
    IF account_kind = 'SYSTEM' AND NEW.balance_after_cents IS NOT NULL THEN
        RAISE EXCEPTION 'a settlement line must leave balance_after_cents empty'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER ledger_entries_balance_after
    AFTER INSERT ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION check_balance_after();
