package com.payflow.paymentapi.messaging;

import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

@Component
public class PaymentEventProducer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventProducer.class);

    private static final String TOPIC = "payment-events";

    private final KafkaTemplate<String, String> kafkaTemplate;

    public PaymentEventProducer(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public Mono<Void> publishPaymentEvent(UUID paymentId, String payload) {
        String key = paymentId.toString();

        return Mono.defer(() ->
                        Mono.fromFuture(kafkaTemplate.send(TOPIC, key, payload)))
                .doOnNext(sendResult -> logSuccessfulSend(paymentId, sendResult))
                .doOnError(error -> log.error(
                        "Failed to publish payment event to topic={} for paymentId={}",
                        TOPIC, paymentId, error))
                .timeout(Duration.ofSeconds(45))
                .then();
    }

    private void logSuccessfulSend(UUID paymentId, SendResult<String, String> sendResult) {
        log.info(
                "Published payment event to topic={} partition={} offset={} for paymentId={}",
                sendResult.getRecordMetadata().topic(),
                sendResult.getRecordMetadata().partition(),
                sendResult.getRecordMetadata().offset(),
                paymentId);
    }
}
