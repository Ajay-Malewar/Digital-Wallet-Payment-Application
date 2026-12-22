package com.walletplatform.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.walletplatform.notification.service.NotificationSender;
import org.apache.kafka.common.TopicPartition;


@Testcontainers
@SpringBootTest(properties = "app.notifications.retry.backoff-ms=100")
class NotificationFlowTest {

    private static final String TOPIC = "wallet.transfers.v1";
    private static final String DEAD_LETTER_TOPIC = TOPIC + ".DLT";
    private static final AtomicLong TXN_IDS = new AtomicLong(1000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    /** Replaces the logging sender: records what was sent, and can be told to fail. */
    static class RecordingSender implements NotificationSender {
        final List<String> sent = new CopyOnWriteArrayList<>();
        final Map<Long, AtomicInteger> failuresLeft = new ConcurrentHashMap<>();

        @Override
        public void send(long userId, long transactionId, String kind, String message) {
            AtomicInteger left = failuresLeft.get(transactionId);
            if (left != null && left.getAndDecrement() > 0) {
                throw new IllegalStateException("simulated provider outage");
            }
            sent.add(userId + ":" + transactionId + ":" + kind);
        }

        List<String> sentFor(long transactionId) {
            return sent.stream().filter(s -> s.contains(":" + transactionId + ":")).toList();
        }
    }

    @TestConfiguration
    static class TestSenderConfig {
        @Bean
        @Primary
        RecordingSender recordingSender() {
            return new RecordingSender();
        }
    }

    @Autowired
    KafkaTemplate<String, String> template;

    @Autowired
    RecordingSender sender;

    @Autowired
    JdbcTemplate jdbc;

    // ---------------------------------------------------------------- helpers

    private static long newTransactionId() {
        return TXN_IDS.incrementAndGet();
    }

    private static String eventJson(long txnId, String type, Long fromUser, long toUser, String amount) {
        return """
                {"transactionId":%d,"transactionType":"%s","fromUserId":%s,"toUserId":%d,
                 "fromWalletId":1,"toWalletId":2,"amount":%s,"currency":"INR","occurredAt":"2026-12-22T10:15:30Z"}
                """.formatted(txnId, type, fromUser == null ? "null" : fromUser, toUser, amount);
    }

    private void publish(String key, String value) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, key, value);
        record.headers().add("event-type", "TransferCompleted".getBytes());
        template.send(record).get();
    }

    private int rowsFor(long txnId) {
        return jdbc.queryForObject("select count(*) from notifications where transaction_id = ?", Integer.class, txnId);
    }

        private boolean deadLetterHas(String key) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 5000);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            // Read the partitions directly: no consumer group, so no join or rebalance delay.
            List<TopicPartition> partitions = consumer.partitionsFor(DEAD_LETTER_TOPIC).stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition()))
                    .toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            long until = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < until) {
                for (var record : consumer.poll(Duration.ofMillis(300))) {
                    if (key.equals(record.key())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- tests

    @Test
    @DisplayName("A transfer notifies both the sender and the receiver")
    void transferNotifiesBothSides() throws Exception {
        long txn = newTransactionId();

        publish(String.valueOf(txn), eventJson(txn, "TRANSFER", 11L, 22L, "30.00"));

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rowsFor(txn)).isEqualTo(2));
        assertThat(sender.sentFor(txn)).containsExactlyInAnyOrder("11:" + txn + ":SENT", "22:" + txn + ":RECEIVED");
    }

    @Test
    @DisplayName("A top-up notifies only the receiver")
    void topUpNotifiesOnlyReceiver() throws Exception {
        long txn = newTransactionId();

        publish(String.valueOf(txn), eventJson(txn, "TOPUP", null, 33L, "100.00"));

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rowsFor(txn)).isEqualTo(1));
        assertThat(sender.sentFor(txn)).containsExactly("33:" + txn + ":TOPUP");
    }

    @Test
    @DisplayName("The same event delivered twice sends each notification once")
    void duplicateEventIsIgnored() throws Exception {
        long txn = newTransactionId();
        String json = eventJson(txn, "TRANSFER", 11L, 22L, "5.00");

        publish(String.valueOf(txn), json);
        publish(String.valueOf(txn), json);

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rowsFor(txn)).isEqualTo(2));
        Thread.sleep(2000);   // give a stray duplicate time to show up
        assertThat(rowsFor(txn)).isEqualTo(2);
        assertThat(sender.sentFor(txn)).hasSize(2);
    }

    @Test
    @DisplayName("A temporary sending failure is retried and the notification is created once")
    void transientFailureIsRetried() throws Exception {
        long txn = newTransactionId();
        sender.failuresLeft.put(txn, new AtomicInteger(2));

        publish(String.valueOf(txn), eventJson(txn, "TRANSFER", 11L, 22L, "7.00"));

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rowsFor(txn)).isEqualTo(2));
        assertThat(sender.sentFor(txn)).hasSize(2);
    }

    @Test
    @DisplayName("A failure that never goes away ends in the dead-letter topic and leaves no notification rows")
    void permanentFailureGoesToDeadLetterTopic() throws Exception {
        long txn = newTransactionId();
        sender.failuresLeft.put(txn, new AtomicInteger(1000));

        publish(String.valueOf(txn), eventJson(txn, "TRANSFER", 11L, 22L, "9.00"));

        await().atMost(Duration.ofSeconds(90)).until(() -> deadLetterHas(String.valueOf(txn)));
        assertThat(rowsFor(txn)).isZero();
        assertThat(sender.sentFor(txn)).isEmpty();
    }

    @Test
    @DisplayName("An unreadable event goes to the dead-letter topic and the next event is still processed")
    void poisonMessageDoesNotBlockTheQueue() throws Exception {
        long good = newTransactionId();
        String poisonKey = "poison-" + good;

        publish(poisonKey, "this is not json {");
        publish(String.valueOf(good), eventJson(good, "TRANSFER", 11L, 22L, "1.00"));

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rowsFor(good)).isEqualTo(2));
        await().atMost(Duration.ofSeconds(60)).until(() -> deadLetterHas(poisonKey));
    }
}