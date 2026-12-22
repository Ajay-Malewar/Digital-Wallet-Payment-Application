package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "app.jwt.secret=" + TestTokens.SECRET)
@AutoConfigureMockMvc
@Testcontainers
class TransferApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final AtomicLong USER_IDS = new AtomicLong(30000);
    private static final String TRANSFERS = "/api/v1/transfers";
    private static final String TOPUP = "/api/v1/wallets/me/topup";

    @Autowired
    MockMvc mvc;

    // ---------------------------------------------------------------- helpers

    private static long newUser() {
        return USER_IDS.incrementAndGet();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private ResultActions send(String path, Long userId, String key, String body) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (userId != null) {
            request.header("Authorization", "Bearer " + TestTokens.forUser(userId));
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private static String transferBody(long toWalletId, String amount) {
        return "{\"toWalletId\":" + toWalletId + ",\"amount\":" + amount + "}";
    }

    private static String topUpBody(String amount) {
        return "{\"amount\":" + amount + "}";
    }

    private long walletIdOf(long userId) throws Exception {
        String json = mvc.perform(get("/api/v1/wallets/me")
                        .header("Authorization", "Bearer " + TestTokens.forUser(userId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private void topUp(long userId, String amount) throws Exception {
        send(TOPUP, userId, key(), topUpBody(amount)).andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- happy path

    @Test
    @DisplayName("Top-up then transfer: money arrives and each response shows the caller's own balance")
    void topUpThenTransfer() throws Exception {
        long a = newUser();
        long b = newUser();
        long walletB = walletIdOf(b);

        send(TOPUP, a, key(), topUpBody("100.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TOPUP"))
                .andExpect(jsonPath("$.balanceAfter").value(100.0));

        send(TRANSFERS, a, key(), transferBody(walletB, "30.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionId").isNumber())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.amount").value(30.0))
                .andExpect(jsonPath("$.balanceAfter").value(70.0))
                .andExpect(jsonPath("$.createdAt").exists());

        mvc.perform(get("/api/v1/wallets/me").header("Authorization", "Bearer " + TestTokens.forUser(b)))
                .andExpect(jsonPath("$.balance").value(30.0));
    }

    @Test
    @DisplayName("Repeating a request with the same Idempotency-Key returns the same result and moves money once")
    void sameKeyReturnsSameResult() throws Exception {
        long a = newUser();
        long b = newUser();
        long walletB = walletIdOf(b);
        topUp(a, "100.00");
        String key = key();

        String first = send(TRANSFERS, a, key, transferBody(walletB, "40.00"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int firstId = ((Number) JsonPath.read(first, "$.transactionId")).intValue();

        send(TRANSFERS, a, key, transferBody(walletB, "40.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionId").value(firstId))
                .andExpect(jsonPath("$.balanceAfter").value(60.0));

        mvc.perform(get("/api/v1/wallets/me").header("Authorization", "Bearer " + TestTokens.forUser(a)))
                .andExpect(jsonPath("$.balance").value(60.0));
    }

    // ---------------------------------------------------------------- business rules

    @Test
    @DisplayName("Reusing a key with a different amount returns 422")
    void sameKeyDifferentAmountIsRejected() throws Exception {
        long a = newUser();
        long b = newUser();
        long walletB = walletIdOf(b);
        topUp(a, "100.00");
        String key = key();
        send(TRANSFERS, a, key, transferBody(walletB, "10.00")).andExpect(status().isCreated());

        send(TRANSFERS, a, key, transferBody(walletB, "20.00")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("Insufficient funds returns 422 without leaking internals")
    void insufficientFundsReturns422() throws Exception {
        long a = newUser();
        long b = newUser();
        long walletB = walletIdOf(b);
        topUp(a, "10.00");

        String body = send(TRANSFERS, a, key(), transferBody(walletB, "10.01"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("Insufficient funds"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("Exception").doesNotContain("at com.");
    }

    @Test
    @DisplayName("Sending money to your own wallet returns 422")
    void selfTransferReturns422() throws Exception {
        long a = newUser();
        topUp(a, "10.00");

        send(TRANSFERS, a, key(), transferBody(walletIdOf(a), "1.00")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("An unknown receiver wallet returns 404")
    void unknownReceiverReturns404() throws Exception {
        long a = newUser();
        topUp(a, "10.00");

        send(TRANSFERS, a, key(), transferBody(999_999_999L, "1.00")).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- input validation

    @Test
    @DisplayName("Missing Idempotency-Key header returns 400")
    void missingKeyReturns400() throws Exception {
        long a = newUser();
        long b = newUser();

        send(TRANSFERS, a, null, transferBody(walletIdOf(b), "1.00")).andExpect(status().isBadRequest());
        send(TOPUP, a, null, topUpBody("1.00")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("An Idempotency-Key longer than 64 characters returns 400")
    void tooLongKeyReturns400() throws Exception {
        long a = newUser();

        send(TOPUP, a, "x".repeat(65), topUpBody("1.00")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Invalid transfer fields return 400 with a message per field")
    void invalidFieldsReturn400() throws Exception {
        long a = newUser();

        send(TRANSFERS, a, key(), transferBody(-1, "-5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.toWalletId").exists())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    @DisplayName("More than two decimal places returns 400")
    void tooManyDecimalsReturn400() throws Exception {
        long a = newUser();

        send(TOPUP, a, key(), topUpBody("10.123"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    // ---------------------------------------------------------------- security

    @Test
    @DisplayName("Both endpoints require a token")
    void noTokenReturns401() throws Exception {
        send(TRANSFERS, null, key(), transferBody(2, "1.00")).andExpect(status().isUnauthorized());
        send(TOPUP, null, key(), topUpBody("1.00")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A token for the funding wallet (user id 0) is forbidden")
    void fundingWalletTokenIsForbidden() throws Exception {
        send(TRANSFERS, 0L, key(), transferBody(2, "1.00")).andExpect(status().isForbidden());
        send(TOPUP, 0L, key(), topUpBody("1.00")).andExpect(status().isForbidden());
    }
}