-- 1. System funding account -------------------------------------------------
-- Normal wallets may never go below zero. The funding wallet may, because money
-- enters the platform as a debit from it (a top-up).
ALTER TABLE wallets DROP CONSTRAINT ck_wallet_balance_non_negative;
ALTER TABLE wallets ADD COLUMN system_account BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE wallets ADD CONSTRAINT ck_wallet_balance_rule
    CHECK (system_account OR balance >= 0);

INSERT INTO wallets (user_id, currency, balance, status, system_account)
VALUES (0, 'INR', 0, 'ACTIVE', TRUE);

-- 2. Transaction type -------------------------------------------------------
ALTER TABLE transactions ADD COLUMN type VARCHAR(20) NOT NULL DEFAULT 'TRANSFER';

-- 3. Idempotency scoped per sender wallet -----------------------------------
-- Two different users may send the same key without colliding.
ALTER TABLE transactions DROP CONSTRAINT IF EXISTS transactions_idempotency_key_key;
ALTER TABLE transactions ADD CONSTRAINT uq_txn_wallet_idempotency
    UNIQUE (from_wallet_id, idempotency_key);

-- Hash of the request (receiver and amount). Reusing a key with a different
-- request is rejected, which catches client bugs.
ALTER TABLE transactions ADD COLUMN request_hash VARCHAR(64);