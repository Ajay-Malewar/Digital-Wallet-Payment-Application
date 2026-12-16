-- Hibernate maps a Java String to VARCHAR. The V1 table used CHAR(3),
-- which fails Hibernate's schema validation at startup.
ALTER TABLE wallets ALTER COLUMN currency TYPE VARCHAR(3);