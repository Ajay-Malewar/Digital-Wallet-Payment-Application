package com.walletplatform.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record StatementEntry(
        Long transactionId,
        String transactionType,
        String entryType,
        BigDecimal amount,
        BigDecimal balanceAfter,
        Long counterpartyWalletId,
        Instant createdAt) {
}