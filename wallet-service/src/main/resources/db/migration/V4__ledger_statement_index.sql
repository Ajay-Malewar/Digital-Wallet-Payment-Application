-- Statements filter by wallet and order by id (the true order of balance changes).
-- This index replaces the earlier (wallet_id, created_at) one.
CREATE INDEX idx_ledger_wallet_id_desc ON ledger_entries (wallet_id, id DESC);
DROP INDEX idx_ledger_wallet_created;