package com.walletplatform.notification.service;

import java.math.RoundingMode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.walletplatform.notification.event.TransferCompletedEvent;
import com.walletplatform.notification.repo.NotificationStore;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationStore store;
    private final NotificationSender sender;

    public NotificationService(NotificationStore store, NotificationSender sender) {
        this.store = store;
        this.sender = sender;
    }

    /**
     * One database transaction per event. If sending fails, the inserts roll back and the event is retried
     * from a clean state. A redelivered event finds its rows already there and sends nothing.
     */
    @Transactional
    public void handle(TransferCompletedEvent event) {
        long txnId = event.transactionId();
        String amount = event.currency() + " " + event.amount().setScale(2, RoundingMode.HALF_UP).toPlainString();
        boolean topUp = "TOPUP".equals(event.transactionType());

        if (!topUp && event.fromUserId() != null) {
            notifyOnce(txnId, event.fromUserId(), "SENT",
                    "You sent " + amount + " (transaction " + txnId + ")");
        }
        if (topUp) {
            notifyOnce(txnId, event.toUserId(), "TOPUP",
                    amount + " was added to your wallet (transaction " + txnId + ")");
        } else {
            notifyOnce(txnId, event.toUserId(), "RECEIVED",
                    "You received " + amount + " (transaction " + txnId + ")");
        }
    }

    private void notifyOnce(long transactionId, long userId, String kind, String message) {
        if (store.insertIfAbsent(transactionId, userId, kind, message)) {
            sender.send(userId, transactionId, kind, message);
        } else {
            log.debug("Duplicate event ignored: txnId={} userId={} kind={}", transactionId, userId, kind);
        }
    }
}