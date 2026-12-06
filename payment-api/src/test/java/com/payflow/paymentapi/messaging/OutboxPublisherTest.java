package com.payflow.paymentapi.messaging;

import java.util.UUID;

import com.payflow.paymentapi.entity.OutboxEvent;
import com.payflow.paymentapi.repository.OutboxEventRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class OutboxPublisherTest {

    @Test
    void malformedPayloadMarksEventFailedWithoutPublishing() {
        OutboxEventRepository outboxEventRepository =
                Mockito.mock(OutboxEventRepository.class);
        PaymentEventProducer paymentEventProducer =
                Mockito.mock(PaymentEventProducer.class);

        Json payload = Mockito.mock(Json.class);
        Mockito.when(payload.asString())
                .thenThrow(new RuntimeException("Malformed JSON payload"));

        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();

        OutboxEvent event = new OutboxEvent();
        event.setId(eventId);
        event.setAggregateId(aggregateId);
        event.setEventType("PAYMENT_CREATED");
        event.setPayload(payload);

        Mockito.when(outboxEventRepository.markAsFailed(
                        ArgumentMatchers.eq(eventId),
                        ArgumentMatchers.contains("Unreadable outbox payload")))
                .thenReturn(Mono.just(true));

        OutboxPublisher publisher = new OutboxPublisher(
                outboxEventRepository,
                paymentEventProducer);

        StepVerifier.create(publisher.publishEvent(event))
                .verifyComplete();

        Mockito.verify(outboxEventRepository, Mockito.times(1))
                .markAsFailed(
                        ArgumentMatchers.eq(eventId),
                        ArgumentMatchers.contains("Unreadable outbox payload"));
        Mockito.verify(paymentEventProducer, Mockito.never())
                .publishPaymentEvent(
                        ArgumentMatchers.any(UUID.class),
                        ArgumentMatchers.anyString());
    }

    @Test
    void malformedPayloadDatabaseFailureCompletesWithoutPublishing() {
        OutboxEventRepository outboxEventRepository =
                Mockito.mock(OutboxEventRepository.class);
        PaymentEventProducer paymentEventProducer =
                Mockito.mock(PaymentEventProducer.class);

        Json payload = Mockito.mock(Json.class);
        Mockito.when(payload.asString())
                .thenThrow(new RuntimeException("Malformed JSON payload"));

        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();

        OutboxEvent event = new OutboxEvent();
        event.setId(eventId);
        event.setAggregateId(aggregateId);
        event.setEventType("PAYMENT_CREATED");
        event.setPayload(payload);

        Mockito.when(outboxEventRepository.markAsFailed(
                        ArgumentMatchers.eq(eventId),
                        ArgumentMatchers.contains("Unreadable outbox payload")))
                .thenReturn(Mono.error(new RuntimeException("Database unavailable")));

        OutboxPublisher publisher = new OutboxPublisher(
                outboxEventRepository,
                paymentEventProducer);

        StepVerifier.create(publisher.publishEvent(event))
                .verifyComplete();

        Mockito.verify(outboxEventRepository, Mockito.times(1))
                .markAsFailed(
                        ArgumentMatchers.eq(eventId),
                        ArgumentMatchers.contains("Unreadable outbox payload"));
        Mockito.verify(paymentEventProducer, Mockito.never())
                .publishPaymentEvent(
                        ArgumentMatchers.any(UUID.class),
                        ArgumentMatchers.anyString());
    }
}
