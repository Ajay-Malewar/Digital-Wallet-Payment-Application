package com.walletplatform.wallet.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@ConditionalOnProperty(name = "app.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaTopicConfig {

    @Bean
    NewTopic transfersTopic(@Value("${app.outbox.topic}") String name) {
        // 3 partitions allow 3 parallel consumers. 1 replica because there is a single local broker.
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}