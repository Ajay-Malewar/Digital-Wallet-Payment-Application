package com.walletplatform.notification.event;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferCompletedEvent(
        Long transactionId,
        String transactionType,
        Long fromUserId,
        Long toUserId,
        BigDecimal amount,
        String currency,
        Instant occurredAt) {

    public boolean isValid() {
        return transactionId != null && toUserId != null && transactionType != null
                && currency != null && amount != null && amount.signum() > 0;
    }
}