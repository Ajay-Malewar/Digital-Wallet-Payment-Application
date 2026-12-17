package com.walletplatform.wallet.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TransferRequest(
        @NotNull @Positive Long toWalletId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2,
                message = "must have at most 2 decimal places") BigDecimal amount) {
}