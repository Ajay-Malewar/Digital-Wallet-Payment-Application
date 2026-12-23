package com.walletplatform.notification.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import com.walletplatform.notification.exception.InvalidEventException;

@Configuration
public class KafkaConfig {

    /** The dead-letter topic is the source topic plus this suffix. Used in one place so they cannot drift apart. */
    static final String DEAD_LETTER_SUFFIX = ".DLT";

    /** Declared here as well as in the wallet service, so the start order of the two services does not matter. */
    @Bean
    NewTopic transfersTopic(@Value("${app.notifications.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    /** Dead letters keep their partition number, so this topic needs as many partitions as the source. */
    @Bean
    NewTopic deadLetterTopic(@Value("${app.notifications.topic}") String topic) {
        return TopicBuilder.name(topic + DEAD_LETTER_SUFFIX).partitions(3).replicas(1).build();
    }

    /** Retries a failing event, then parks it in the dead-letter topic so it cannot block the ones behind it. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template,
            @Value("${app.notifications.retry.backoff-ms}") long backoffMs,
            @Value("${app.notifications.retry.max-retries}") long maxRetries) {

        // Name the destination explicitly: the framework's default suffix differs between versions.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, record.partition()));

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(backoffMs, maxRetries));
        handler.addNotRetryableExceptions(InvalidEventException.class);   // retrying cannot fix a bad payload
        return handler;
    }
}