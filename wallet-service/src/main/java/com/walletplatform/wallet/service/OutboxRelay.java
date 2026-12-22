package com.walletplatform.wallet.service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.walletplatform.wallet.domain.OutboxEvent;
import com.walletplatform.wallet.repo.OutboxEventRepository;

@Component
@ConditionalOnProperty(name = "app.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int MAX_BATCHES_PER_RUN = 20;

    private final OutboxEventRepository events;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final String topic;
    private final int batchSize;

    public OutboxRelay(OutboxEventRepository events, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
            @Value("${app.outbox.topic}") String topic,
            @Value("${app.outbox.relay.batch-size:50}") int batchSize) {
        this.events = events;
        this.kafka = kafka;
        this.tx = tx;
        this.topic = topic;
        this.batchSize = batchSize;
    }

        @Scheduled(fixedDelayString = "${app.outbox.relay.interval-ms:1000}")
    public void run() {
        try {
            for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
                Integer sent = tx.execute(status -> publishBatch());
                if (sent == null || sent < batchSize) {
                    return;   // nothing left, or stopped on a failure: try again on the next run
                }
            }
        } catch (RuntimeException e) {
            // Database restarting or unreachable: one line, then retry on the next run.
            log.warn("Outbox relay run failed ({}). Will retry.", e.getClass().getSimpleName());
        }
    }

    private int publishBatch() {
        List<OutboxEvent> batch = events.lockNextBatch(batchSize);
        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                kafka.send(toRecord(event)).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                // Stop here so events stay in order. Never log the payload.
                log.warn("Outbox relay could not publish eventId={} ({}). Will retry.",
                        event.getId(), e.getClass().getSimpleName());
                break;
            }
            event.markPublished();   // saved when this transaction commits
            sent++;
        }
        if (sent > 0) {
            log.info("Outbox relay published {} event(s)", sent);
        }
        return sent;
    }

    private ProducerRecord<String, String> toRecord(OutboxEvent event) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, event.getAggregateId(), event.getPayload());
        record.headers().add("event-type", event.getEventType().getBytes(StandardCharsets.UTF_8));
        record.headers().add("event-id", String.valueOf(event.getId()).getBytes(StandardCharsets.UTF_8));
        return record;
    }
}