CREATE TABLE accounts (
    id             UUID        PRIMARY KEY,
    account_number TEXT        NOT NULL,
    kind           TEXT        NOT NULL,
    owner_subject  TEXT,                 -- user ID from the login token
    type           TEXT,
    currency       TEXT        NOT NULL,
    status         TEXT        NOT NULL,
    balance_cents  BIGINT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT accounts_number_unique        UNIQUE (account_number),
    CONSTRAINT accounts_number_format        CHECK (account_number ~ '^[0-9]{12}$'),
    CONSTRAINT accounts_kind_valid           CHECK (kind IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT accounts_type_valid           CHECK (type IN ('CHEQUING', 'SAVINGS')),
    CONSTRAINT accounts_currency_valid       CHECK (currency = 'CAD'),
    CONSTRAINT accounts_status_valid         CHECK (status IN ('ACTIVE', 'FROZEN')),
    CONSTRAINT accounts_balance_not_negative CHECK (balance_cents >= 0),

    -- Customer accounts need an owner, a type and a balance. The bank's own account has none.
    CONSTRAINT accounts_fields_match_kind CHECK (
        kind NOT IN ('CUSTOMER', 'SYSTEM')
        OR (kind = 'CUSTOMER' AND num_nulls(owner_subject, type, balance_cents) = 0)
        OR (kind = 'SYSTEM' AND num_nonnulls(owner_subject, type, balance_cents) = 0)
    )
);

CREATE INDEX accounts_owner_subject ON accounts (owner_subject);

-- At most one SYSTEM account can exist.
CREATE UNIQUE INDEX accounts_single_system ON accounts (kind) WHERE kind = 'SYSTEM';

-- The settlement account: the bank's side of every deposit and withdrawal.
-- Its balance is calculated from the ledger, never stored.
INSERT INTO accounts (id, account_number, kind, currency, status)
VALUES ('00000000-0000-0000-0000-000000000001', '000000000000', 'SYSTEM', 'CAD', 'ACTIVE');

-- The service may add and read accounts, but change only these two columns.
GRANT SELECT, INSERT ON accounts TO ledger_app;
GRANT UPDATE (balance_cents, status) ON accounts TO ledger_app;
