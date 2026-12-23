package com.walletplatform.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public void send(long userId, long transactionId, String kind, String message) {
        // Amounts are in the message, so the message is only logged at DEBUG.
        log.info("NOTIFY userId={} txnId={} kind={}", userId, transactionId, kind);
        log.debug("Notification text for userId={}: {}", userId, message);
    }
}