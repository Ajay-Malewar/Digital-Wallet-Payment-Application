package com.walletplatform.wallet.event;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferCompletedEvent(
        Long transactionId,
        String transactionType,
        Long fromUserId,
        Long toUserId,
        Long fromWalletId,
        Long toWalletId,
        BigDecimal amount,
        String currency,
        Instant occurredAt) {
}