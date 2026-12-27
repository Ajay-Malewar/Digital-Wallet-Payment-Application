package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.walletplatform.wallet.domain.OutboxEvent;
import com.walletplatform.wallet.repo.OutboxEventRepository;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class OutboxEventRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    OutboxEventRepository events;

    private OutboxEvent save(String aggregateId) {
        return events.saveAndFlush(new OutboxEvent(aggregateId, "TransferCompleted", "{\"n\":" + aggregateId + "}"));
    }

    @Test
    @DisplayName("The batch holds only unpublished events, oldest first")
    void batchSkipsPublishedAndKeepsOrder() {
        OutboxEvent first = save("1");
        OutboxEvent second = save("2");
        OutboxEvent third = save("3");
        second.markPublished();
        events.flush();

        List<OutboxEvent> batch = events.lockNextBatch(10);

        assertThat(batch).extracting(OutboxEvent::getId).containsExactly(first.getId(), third.getId());
    }

    @Test
    @DisplayName("The batch size is respected")
    void batchRespectsLimit() {
        save("1");
        save("2");
        save("3");

        assertThat(events.lockNextBatch(2)).hasSize(2);
    }
}