package com.walletplatform.wallet.dto;

import java.math.BigDecimal;

import com.walletplatform.wallet.domain.Wallet;

public record WalletResponse(
        Long id,
        Long userId,
        String currency,
        BigDecimal balance,
        String status) {

    public static WalletResponse from(Wallet wallet) {
        return new WalletResponse(
                wallet.getId(),
                wallet.getUserId(),
                wallet.getCurrency(),
                wallet.getBalance(),
                wallet.getStatus());
    }
}