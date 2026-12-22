package com.walletplatform.wallet.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class TransferRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<ConstraintViolation<TransferRequest>> check(Long toWalletId, String amount) {
        return validator.validate(new TransferRequest(toWalletId, amount == null ? null : new BigDecimal(amount)));
    }

    @Test
    @DisplayName("A normal request is valid")
    void validRequest() {
        assertThat(check(5L, "100.50")).isEmpty();
    }

    @Test
    @DisplayName("Receiver wallet is required")
    void receiverIsRequired() {
        assertThat(check(null, "10.00")).isNotEmpty();
    }

    @Test
    @DisplayName("Receiver wallet id must be positive")
    void receiverMustBePositive() {
        assertThat(check(0L, "10.00")).isNotEmpty();
        assertThat(check(-3L, "10.00")).isNotEmpty();
    }

    @Test
    @DisplayName("Amount is required")
    void amountIsRequired() {
        assertThat(check(5L, null)).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "0.00", "0.001", "-1.00" })
    @DisplayName("Zero, negative and below-one-paisa amounts are rejected")
    void tooSmallAmountsAreRejected(String amount) {
        assertThat(check(5L, amount)).isNotEmpty();
    }

    @Test
    @DisplayName("More than two decimal places is rejected")
    void tooManyDecimals() {
        assertThat(check(5L, "10.123")).isNotEmpty();
    }

    @Test
    @DisplayName("An amount too large for the database column is rejected")
    void tooManyDigits() {
        assertThat(check(5L, "123456789012345678.00")).isNotEmpty();
    }

    @Test
    @DisplayName("The smallest valid amount is accepted")
    void smallestAmountIsAccepted() {
        assertThat(check(5L, "0.01")).isEmpty();
    }
}