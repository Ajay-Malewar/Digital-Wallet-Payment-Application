package com.walletplatform.wallet.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

public record TopUpRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2,
                message = "must have at most 2 decimal places") BigDecimal amount) {
}