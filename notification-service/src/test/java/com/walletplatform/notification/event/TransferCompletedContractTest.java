package com.walletplatform.notification.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

import com.fasterxml.jackson.databind.ObjectMapper;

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
    @DisplayName("The consumer reads the transfer contract file")
    void readsTransferContract() throws Exception {
        TransferCompletedEvent event = mapper.readValue(contract("transfer-completed.v1.json"),
                TransferCompletedEvent.class);

        assertThat(event.isValid()).isTrue();
        assertThat(event.transactionId()).isEqualTo(1001L);
        assertThat(event.transactionType()).isEqualTo("TRANSFER");
        assertThat(event.fromUserId()).isEqualTo(11L);
        assertThat(event.toUserId()).isEqualTo(22L);
        assertThat(event.amount()).isEqualByComparingTo("30.00");
        assertThat(event.currency()).isEqualTo("INR");
        assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-22T10:15:30Z"));
    }

    @Test
    @DisplayName("The consumer reads the top-up contract file, which has no sender")
    void readsTopUpContract() throws Exception {
        TransferCompletedEvent event = mapper.readValue(contract("topup-completed.v1.json"),
                TransferCompletedEvent.class);

        assertThat(event.isValid()).isTrue();
        assertThat(event.transactionType()).isEqualTo("TOPUP");
        assertThat(event.fromUserId()).isNull();
        assertThat(event.toUserId()).isEqualTo(22L);
    }

    @Test
    @DisplayName("Fields the consumer does not know are ignored, so the producer may add fields safely")
    void ignoresUnknownFields() throws Exception {
        String json = contract("transfer-completed.v1.json").replace("\"currency\"", "\"somethingNew\": \"x\", \"currency\"");

        TransferCompletedEvent event = mapper.readValue(json, TransferCompletedEvent.class);

        assertThat(event.isValid()).isTrue();
    }

    @Test
    @DisplayName("An event missing required fields is not valid")
    void rejectsIncompleteEvent() throws Exception {
        TransferCompletedEvent event = mapper.readValue("{\"transactionId\":5}", TransferCompletedEvent.class);

        assertThat(event.isValid()).isFalse();
    }
}