package com.walletplatform.notification.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationStore {

    private final JdbcTemplate jdbc;

    public NotificationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns true if the row was created, false if this transaction and user already have one. */
    public boolean insertIfAbsent(long transactionId, long userId, String kind, String message) {
        int rows = jdbc.update("""
                insert into notifications (transaction_id, user_id, kind, message)
                values (?, ?, ?, ?)
                on conflict (transaction_id, user_id) do nothing
                """, transactionId, userId, kind, message);
        return rows == 1;
    }
}