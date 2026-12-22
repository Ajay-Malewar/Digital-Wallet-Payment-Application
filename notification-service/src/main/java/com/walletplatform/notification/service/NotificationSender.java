package com.walletplatform.notification.service;

public interface NotificationSender {

    /** Delivers one notification. Throws if delivery fails, so the event is retried. */
    void send(long userId, long transactionId, String kind, String message);
}