package com.walletplatform.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.walletplatform.wallet.domain.Transaction;

public record TransferResponse(
        Long transactionId,
        Long fromWalletId,
        Long toWalletId,
        BigDecimal amount,
        String type,
        String status,
        BigDecimal senderBalanceAfter,
        Instant createdAt) {

    public static TransferResponse from(Transaction txn, BigDecimal senderBalanceAfter) {
        return new TransferResponse(
                txn.getId(),
                txn.getFromWalletId(),
                txn.getToWalletId(),
                txn.getAmount(),
                txn.getType().name(),
                txn.getStatus().name(),
                senderBalanceAfter,
                txn.getCreatedAt());
    }
}