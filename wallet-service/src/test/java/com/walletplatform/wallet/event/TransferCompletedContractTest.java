package com.walletplatform.wallet.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Loads only Spring Boot's JSON setup (no database, no Docker), the same ObjectMapper the service uses. */
@SpringBootTest(classes = JacksonAutoConfiguration.class)
class TransferCompletedContractTest {

    @Autowired
    ObjectMapper mapper;

    private static String contract(String name) throws IOException {
        try (InputStream in = TransferCompletedContractTest.class.getResourceAsStream("/contracts/events/" + name)) {
            assertThat(in).as("contract file " + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("A transfer event is written exactly as the contract says")
    void transferEventMatchesContract() throws Exception {
        TransferCompletedEvent event = new TransferCompletedEvent(1001L, "TRANSFER", 11L, 22L, 5L, 6L,
                new BigDecimal("30.00"), "INR", Instant.parse("2026-12-22T10:15:30Z"));

        // STRICT: no missing, renamed or extra fields. Changing the event means changing the contract file too.
        JSONAssert.assertEquals(contract("transfer-completed.v1.json"),
                mapper.writeValueAsString(event), JSONCompareMode.STRICT);
    }

    @Test
    @DisplayName("A top-up event is written exactly as the contract says, with no sender user")
    void topUpEventMatchesContract() throws Exception {
        TransferCompletedEvent event = new TransferCompletedEvent(1002L, "TOPUP", null, 22L, 1L, 6L,
                new BigDecimal("100.00"), "INR", Instant.parse("2026-12-22T10:20:00Z"));

        JSONAssert.assertEquals(contract("topup-completed.v1.json"),
                mapper.writeValueAsString(event), JSONCompareMode.STRICT);
    }
}