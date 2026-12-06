package com.payflow.paymentworker.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.payflow.paymentworker.entity.Payment;
import com.payflow.paymentworker.entity.PaymentStatus;
import com.payflow.paymentworker.event.PaymentEvent;
import com.payflow.paymentworker.repository.PaymentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@SpringBootTest
class PaymentProcessingServiceIntegrationTest {

    @Autowired
    private PaymentProcessingService paymentProcessingService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private DatabaseClient databaseClient;

    private UUID paymentId;
    private UUID eventId;

    @AfterEach
    void tearDown() {
        Mono<Void> deleteProcessedEvent = eventId == null
                ? Mono.empty()
                : databaseClient.sql("DELETE FROM processed_events WHERE event_id = :eventId")
                        .bind("eventId", eventId)
                        .fetch()
                        .rowsUpdated()
                        .then();

        Mono<Void> cleanup = deleteProcessedEvent
                .then(paymentId == null
                        ? Mono.empty()
                        : paymentRepository.deleteById(paymentId).then());

        StepVerifier.create(cleanup).verifyComplete();
    }

    @Test
    void successfullyProcessesPendingPayment() {
        paymentId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String orderId = "integration-order-" + UUID.randomUUID();
        Instant now = Instant.now();

        Payment payment = new Payment();
        payment.setId(paymentId);
        payment.setOrderId(orderId);
        payment.setUserId(userId);
        payment.setAmount(new BigDecimal("125.50"));
        payment.setCurrency("USD");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        payment.setIdempotencyKey("integration-key-" + UUID.randomUUID());

        PaymentEvent event = new PaymentEvent(
                eventId,
                "PAYMENT_CREATED",
                paymentId,
                orderId,
                userId,
                new BigDecimal("125.50"),
                "USD",
                "PENDING");

        StepVerifier.create(paymentRepository.save(payment)
                        .flatMap(savedPayment -> paymentProcessingService.process(event)))
                .assertNext(processedEvent -> {
                    org.junit.jupiter.api.Assertions.assertEquals(eventId, processedEvent.getEventId());
                    org.junit.jupiter.api.Assertions.assertEquals(paymentId, processedEvent.getPaymentId());
                })
                .verifyComplete();

        StepVerifier.create(paymentRepository.findById(paymentId))
                .assertNext(reloadedPayment ->
                        org.junit.jupiter.api.Assertions.assertEquals(
                                PaymentStatus.SUCCESS,
                                reloadedPayment.getStatus()))
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS event_count
                        FROM processed_events
                        WHERE event_id = :eventId
                        """)
                        .bind("eventId", eventId)
                        .map((row, metadata) -> row.get("event_count", Long.class))
                        .one())
                .assertNext(count ->
                        org.junit.jupiter.api.Assertions.assertEquals(1L, count))
                .verifyComplete();
    }

    @Test
    void duplicateEventDoesNotProcessPaymentTwice() {
        paymentId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String orderId = "duplicate-integration-order-" + UUID.randomUUID();
        Instant now = Instant.now();

        Payment payment = new Payment();
        payment.setId(paymentId);
        payment.setOrderId(orderId);
        payment.setUserId(userId);
        payment.setAmount(new BigDecimal("75.25"));
        payment.setCurrency("EUR");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        payment.setIdempotencyKey("duplicate-integration-key-" + UUID.randomUUID());

        PaymentEvent event = new PaymentEvent(
                eventId,
                "PAYMENT_CREATED",
                paymentId,
                orderId,
                userId,
                new BigDecimal("75.25"),
                "EUR",
                "PENDING");

        StepVerifier.create(paymentRepository.save(payment)
                        .flatMap(savedPayment -> paymentProcessingService.process(event)))
                .assertNext(processedEvent -> {
                    org.junit.jupiter.api.Assertions.assertEquals(eventId, processedEvent.getEventId());
                    org.junit.jupiter.api.Assertions.assertEquals(paymentId, processedEvent.getPaymentId());
                })
                .verifyComplete();

        StepVerifier.create(paymentProcessingService.process(event))
                .verifyComplete();

        StepVerifier.create(paymentRepository.findById(paymentId))
                .assertNext(reloadedPayment ->
                        org.junit.jupiter.api.Assertions.assertEquals(
                                PaymentStatus.SUCCESS,
                                reloadedPayment.getStatus()))
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS event_count
                        FROM processed_events
                        WHERE event_id = :eventId
                        """)
                        .bind("eventId", eventId)
                        .map((row, metadata) -> row.get("event_count", Long.class))
                        .one())
                .assertNext(count ->
                        org.junit.jupiter.api.Assertions.assertEquals(1L, count))
                .verifyComplete();
    }

    @Test
    void failedProcessingRollsBackEventClaim() {
        paymentId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String orderId = "rollback-integration-order-" + UUID.randomUUID();
        Instant now = Instant.now();

        Payment payment = new Payment();
        payment.setId(paymentId);
        payment.setOrderId(orderId);
        payment.setUserId(userId);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("USD");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        payment.setIdempotencyKey("rollback-integration-key-" + UUID.randomUUID());

        PaymentEvent event = new PaymentEvent(
                eventId,
                "PAYMENT_CREATED",
                paymentId,
                orderId,
                userId,
                new BigDecimal("100.01"),
                "USD",
                "PENDING");

        StepVerifier.create(paymentRepository.save(payment)
                        .flatMap(savedPayment -> paymentProcessingService.process(event)))
                .expectErrorSatisfies(error -> {
                    org.junit.jupiter.api.Assertions.assertInstanceOf(
                            IllegalStateException.class, error);
                    org.junit.jupiter.api.Assertions.assertTrue(
                            error.getMessage().contains("Amount mismatch"));
                })
                .verify();

        StepVerifier.create(paymentRepository.findById(paymentId))
                .assertNext(reloadedPayment ->
                        org.junit.jupiter.api.Assertions.assertEquals(
                                PaymentStatus.PENDING,
                                reloadedPayment.getStatus()))
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS event_count
                        FROM processed_events
                        WHERE event_id = :eventId
                        """)
                        .bind("eventId", eventId)
                        .map((row, metadata) -> row.get("event_count", Long.class))
                        .one())
                .assertNext(count ->
                        org.junit.jupiter.api.Assertions.assertEquals(0L, count))
                .verifyComplete();
    }
}
