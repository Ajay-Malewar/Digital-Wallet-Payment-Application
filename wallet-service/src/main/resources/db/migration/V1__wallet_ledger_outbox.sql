-- Wallets: one per user. user_id points to the User Service (MySQL), so no foreign key across databases.
CREATE TABLE wallets (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT         NOT NULL UNIQUE,
    currency   CHAR(3)        NOT NULL DEFAULT 'INR',
    balance    NUMERIC(19, 2) NOT NULL DEFAULT 0,
    status     VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    version    BIGINT         NOT NULL DEFAULT 0,          -- optimistic locking
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_wallet_balance_non_negative CHECK (balance >= 0)
);

-- Transactions: idempotency_key is unique so a retried request cannot create a second transfer.
CREATE TABLE transactions (
    id              BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(100)   NOT NULL UNIQUE,
    from_wallet_id  BIGINT         NOT NULL REFERENCES wallets (id),
    to_wallet_id    BIGINT         NOT NULL REFERENCES wallets (id),
    amount          NUMERIC(19, 2) NOT NULL,
    status          VARCHAR(20)    NOT NULL,                -- COMPLETED, HELD, FAILED
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_txn_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_txn_different_wallets CHECK (from_wallet_id <> to_wallet_id)
);

-- Double-entry ledger: every transaction has one DEBIT and one CREDIT row of equal amount.
CREATE TABLE ledger_entries (
    id             BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT         NOT NULL REFERENCES transactions (id),
    wallet_id      BIGINT         NOT NULL REFERENCES wallets (id),
    entry_type     VARCHAR(6)     NOT NULL CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    amount         NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    balance_after  NUMERIC(19, 2) NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_wallet_created ON ledger_entries (wallet_id, created_at DESC);

-- Outbox: events saved in the same DB transaction, then published to Kafka by a relay.
CREATE TABLE outbox_events (
    id           BIGSERIAL PRIMARY KEY,
    aggregate_id VARCHAR(100) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    published    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_outbox_unpublished ON outbox_events (published, id) WHERE published = FALSE;

CREATE TABLE audit_log (
    id         BIGSERIAL PRIMARY KEY,
    actor      VARCHAR(100) NOT NULL,
    action     VARCHAR(100) NOT NULL,
    entity     VARCHAR(100) NOT NULL,
    details    JSONB,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
