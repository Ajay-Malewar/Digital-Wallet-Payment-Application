package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.jayway.jsonpath.JsonPath;
import com.walletplatform.wallet.dto.TopUpRequest;
import com.walletplatform.wallet.dto.TransferRequest;
import com.walletplatform.wallet.repo.OutboxEventRepository;
import com.walletplatform.wallet.service.TransferService;
import com.walletplatform.wallet.service.WalletService;
import org.springframework.test.annotation.DirtiesContext;

@Testcontainers
@SpringBootTest(properties = {
        "app.jwt.secret=" + TestTokens.SECRET,
        "app.outbox.relay.enabled=true",
        "app.outbox.relay.interval-ms=200" })
@DirtiesContext
class OutboxRelayTest {

    private static final String TOPIC = "wallet.transfers.v1";
    private static final AtomicLong USER_IDS = new AtomicLong(60000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    TransferService transfers;

    @Autowired
    WalletService walletService;

    @Autowired
    OutboxEventRepository outbox;

    // ---------------------------------------------------------------- helpers

    private static long newUser() {
        return USER_IDS.incrementAndGet();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private KafkaConsumer<String, String> newConsumer() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        consumer.subscribe(List.of(TOPIC));
        return consumer;
    }

    private Long sendMoney(long from, long to, String amount) {
        Long toWalletId = walletService.getOrCreate(to).getId();
        return transfers.transfer(from, key(), new TransferRequest(toWalletId, money(amount))).transactionId();
    }

    private boolean isPublished(String aggregateId) {
        return outbox.findAll().stream()
                .filter(e -> e.getAggregateId().equals(aggregateId))
                .allMatch(e -> e.isPublished());
    }

    // ---------------------------------------------------------------- tests

    @Test
    @DisplayName("A transfer's event reaches Kafka with the right key, headers and payload, and is marked published")
    void eventReachesKafka() {
        long a = newUser();
        long b = newUser();
        transfers.topUp(a, key(), new TopUpRequest(money("100.00")));
        String expectedKey = String.valueOf(sendMoney(a, b, "30.00"));

        List<ConsumerRecord<String, String>> seen = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(seen::add);
                assertThat(seen).anyMatch(r -> expectedKey.equals(r.key()));
            });
        }

        ConsumerRecord<String, String> record = seen.stream()
                .filter(r -> expectedKey.equals(r.key())).findFirst().orElseThrow();
        assertThat(JsonPath.<String>read(record.value(), "$.transactionType")).isEqualTo("TRANSFER");
        assertThat(((Number) JsonPath.read(record.value(), "$.toUserId")).longValue()).isEqualTo(b);
        assertThat(new String(record.headers().lastHeader("event-type").value(), StandardCharsets.UTF_8))
                .isEqualTo("TransferCompleted");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(isPublished(expectedKey)).isTrue());
    }

    @Test
    @DisplayName("Every event is published exactly once when Kafka is healthy")
    void eachEventIsPublishedOnce() {
        long a = newUser();
        long b = newUser();
        transfers.topUp(a, key(), new TopUpRequest(money("100.00")));
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            keys.add(String.valueOf(sendMoney(a, b, "5.00")));
        }

        List<ConsumerRecord<String, String>> seen = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(seen::add);
                assertThat(seen.stream().map(ConsumerRecord::key).collect(Collectors.toSet())).containsAll(keys);
            });
            // keep listening briefly, so a stray duplicate would show up
            long until = System.currentTimeMillis() + 2000;
            while (System.currentTimeMillis() < until) {
                consumer.poll(Duration.ofMillis(300)).forEach(seen::add);
            }
        }

        for (String k : keys) {
            assertThat(seen.stream().filter(r -> k.equals(r.key())).count()).isEqualTo(1);
            assertThat(isPublished(k)).isTrue();
        }
    }
}