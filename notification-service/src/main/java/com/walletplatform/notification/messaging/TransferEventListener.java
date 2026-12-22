package com.walletplatform.notification.messaging;

import java.nio.charset.StandardCharsets;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.walletplatform.notification.event.TransferCompletedEvent;
import com.walletplatform.notification.exception.InvalidEventException;
import com.walletplatform.notification.service.NotificationService;

@Component
public class TransferEventListener {

    private static final Logger log = LoggerFactory.getLogger(TransferEventListener.class);
    private static final String EXPECTED_TYPE = "TransferCompleted";

    private final ObjectMapper mapper;
    private final NotificationService notifications;

    public TransferEventListener(ObjectMapper mapper, NotificationService notifications) {
        this.mapper = mapper;
        this.notifications = notifications;
    }

    @KafkaListener(topics = "${app.notifications.topic}")
    public void onMessage(ConsumerRecord<String, String> record) {
        if (!isExpectedType(record)) {
            log.debug("Ignoring an event of another type");
            return;
        }
        TransferCompletedEvent event = parse(record.value());
        log.debug("Received TransferCompleted txnId={} partition={} offset={}",
                event.transactionId(), record.partition(), record.offset());
        notifications.handle(event);
    }

    private static boolean isExpectedType(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader("event-type");
        return header == null || EXPECTED_TYPE.equals(new String(header.value(), StandardCharsets.UTF_8));
    }

    private TransferCompletedEvent parse(String json) {
        TransferCompletedEvent event;
        try {
            event = mapper.readValue(json, TransferCompletedEvent.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new InvalidEventException("Event payload is not valid JSON");
        }
        if (event == null || !event.isValid()) {
            throw new InvalidEventException("Event is missing required fields");
        }
        return event;
    }
}