package com.payflow.paymentworker.consumer;

import com.payflow.paymentworker.entity.ProcessedEvent;
import com.payflow.paymentworker.event.PaymentEvent;
import com.payflow.paymentworker.service.PaymentProcessingService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final ObjectMapper objectMapper;
    private final PaymentProcessingService paymentProcessingService;

    public PaymentEventConsumer(
            ObjectMapper objectMapper,
            PaymentProcessingService paymentProcessingService) {
        this.objectMapper = objectMapper;
        this.paymentProcessingService = paymentProcessingService;
    }

    @KafkaListener(topics = "payment-events", groupId = "payment-worker-group")
    public void listen(ConsumerRecord<String, String> record) {
        final PaymentEvent event;
        try {
            event = objectMapper.readValue(record.value(), PaymentEvent.class);
        } catch (Exception exception) {
            log.error("Malformed payment event JSON from Kafka topic payment-events with key {}: {}",
                    record.key(), exception.getMessage(), exception);
            throw new IllegalArgumentException("Malformed payment event JSON", exception);
        }

        String validationError = validate(event);
        if (validationError != null) {
            log.error("Invalid payment event with key {}: {}", record.key(), validationError);
            throw new IllegalArgumentException(validationError);
        }

        log.info("Received valid payment event - eventId: {}, eventType: {}, paymentId: {}, amount: {}",
                event.eventId(), event.eventType(), event.paymentId(), event.amount());

        try {
            ProcessedEvent processedEvent = paymentProcessingService.process(event).block();

            if (processedEvent == null) {
                log.info("Payment event was already processed - eventId: {}, paymentId: {}",
                        event.eventId(), event.paymentId());
            } else {
                log.info("Successfully processed payment event - eventId: {}, paymentId: {}",
                        processedEvent.getEventId(), processedEvent.getPaymentId());
            }
        } catch (RuntimeException exception) {
            log.error("Failed to process payment event - eventId: {}, paymentId: {}",
                    event.eventId(), event.paymentId(), exception);
            throw exception;
        }
    }

    private String validate(PaymentEvent event) {
        if (event.eventId() == null) {
            return "eventId must not be null";
        }
        if (!"PAYMENT_CREATED".equals(event.eventType())) {
            return "eventType must equal PAYMENT_CREATED";
        }
        if (event.paymentId() == null) {
            return "paymentId must not be null";
        }
        if (event.orderId() == null || event.orderId().isBlank()) {
            return "orderId must not be blank";
        }
        if (event.userId() == null) {
            return "userId must not be null";
        }
        if (event.amount() == null
                || event.amount().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            return "amount must be greater than zero";
        }
        if (event.currency() == null || event.currency().isBlank()) {
            return "currency must not be blank";
        }
        if (event.status() == null || event.status().isBlank()) {
            return "status must not be blank";
        }
        return null;
    }
}
