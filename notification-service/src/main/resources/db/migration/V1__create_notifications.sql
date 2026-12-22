-- One row per notification actually created. The unique key is what makes redelivered events harmless.
CREATE TABLE notifications (
    id             BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT       NOT NULL,
    user_id        BIGINT       NOT NULL,
    kind           VARCHAR(20)  NOT NULL,   -- SENT, RECEIVED or TOPUP
    message        VARCHAR(255) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_notification_txn_user UNIQUE (transaction_id, user_id)
);
CREATE INDEX idx_notifications_user ON notifications (user_id, id DESC);