package com.payflow.paymentapi.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.payflow.paymentapi.entity.OutboxEvent;
import com.payflow.paymentapi.entity.OutboxEventStatus;
import com.payflow.paymentapi.entity.Payment;
import com.payflow.paymentapi.exception.PaymentIdempotencyConflictException;
import com.payflow.paymentapi.repository.OutboxEventRepository;
import com.payflow.paymentapi.repository.PaymentRepository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Mono;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final TransactionalOperator transactionalOperator;
    private final ObjectMapper objectMapper;

    public PaymentService(
            PaymentRepository paymentRepository,
            OutboxEventRepository outboxEventRepository,
            TransactionalOperator transactionalOperator,
            ObjectMapper objectMapper) {
        this.paymentRepository = paymentRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.transactionalOperator = transactionalOperator;
        this.objectMapper = objectMapper;
    }

    public Mono<Payment> createPayment(
            String orderId,
            UUID userId,
            BigDecimal amount,
            String currency,
            String idempotencyKey) {
        return paymentRepository.findByIdempotencyKey(idempotencyKey)
                .doOnNext(existingPayment -> log.info(
                        "Idempotency lookup found existing payment {} for key {}",
                        existingPayment.getId(), idempotencyKey))
                .flatMap(existingPayment -> resolveExistingPayment(
                        existingPayment, orderId, userId, amount, currency, idempotencyKey))
                .switchIfEmpty(Mono.defer(() -> {
                    log.info("Idempotency lookup empty for key {}; starting creation branch", idempotencyKey);

                    Payment payment = new Payment(
                            orderId, userId, amount, currency, idempotencyKey);

                    Mono<Payment> createPaymentAndOutbox = paymentRepository.save(payment)
                            .doOnSubscribe(subscription -> log.info(
                                    "About to save payment {} for idempotency key {}",
                                    payment.getId(), idempotencyKey))
                            .doOnNext(savedPayment -> log.info(
                                    "Payment save succeeded with payment ID {}",
                                    savedPayment.getId()))
                            .flatMap(savedPayment -> {
                                OutboxEvent outboxEvent = createOutboxEvent(savedPayment);
                                log.info(
                                        "About to save outbox event: eventId={}, aggregateId={}, eventType={}",
                                        outboxEvent.getId(), outboxEvent.getAggregateId(),
                                        outboxEvent.getEventType());
                                return outboxEventRepository.save(outboxEvent)
                                        .doOnNext(savedEvent -> log.info(
                                                "Outbox save succeeded with event ID {}",
                                                savedEvent.getId()))
                                        .thenReturn(savedPayment);
                            });

                    return transactionalOperator.transactional(createPaymentAndOutbox)
                            .doOnSuccess(savedPayment -> {
                                if (savedPayment != null) {
                                    log.info(
                                            "Transactional publisher completed successfully for payment ID {}",
                                            savedPayment.getId());
                                }
                            })
                            .doOnError(error -> log.error(
                                    "Transactional publisher failed for idempotency key {}",
                                    idempotencyKey, error))
                            .onErrorResume(DuplicateKeyException.class, duplicateException ->
                                    paymentRepository.findByIdempotencyKey(idempotencyKey)
                                            .switchIfEmpty(Mono.error(duplicateException))
                                            .flatMap(existingPayment -> resolveExistingPayment(
                                                    existingPayment,
                                                    orderId,
                                                    userId,
                                                    amount,
                                                    currency,
                                                    idempotencyKey)));
                }));
    }

    private Mono<Payment> resolveExistingPayment(
            Payment existingPayment,
            String orderId,
            UUID userId,
            BigDecimal amount,
            String currency,
            String idempotencyKey) {
        if (isMatchingPayment(existingPayment, orderId, userId, amount, currency)) {
            return Mono.just(existingPayment);
        }

        return Mono.error(new PaymentIdempotencyConflictException(
                "Idempotency-Key '" + idempotencyKey
                        + "' was already used for a different payment request"));
    }

    private boolean isMatchingPayment(
            Payment existingPayment,
            String orderId,
            UUID userId,
            BigDecimal amount,
            String currency) {
        return existingPayment.getOrderId().equals(orderId)
                && existingPayment.getUserId().equals(userId)
                && existingPayment.getAmount().compareTo(amount) == 0
                && existingPayment.getCurrency().equals(currency);
    }

    private OutboxEvent createOutboxEvent(Payment payment) {
        Instant now = Instant.now();

        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(UUID.randomUUID());
        outboxEvent.setAggregateId(payment.getId());
        outboxEvent.setEventType("PAYMENT_CREATED");
        outboxEvent.setPayload(Json.of(createPaymentCreatedPayload(payment, outboxEvent)));
        outboxEvent.setStatus(OutboxEventStatus.PENDING);
        outboxEvent.setAttempts(0);
        outboxEvent.setNextAttemptAt(now);
        outboxEvent.setCreatedAt(now);
        outboxEvent.setUpdatedAt(now);
        outboxEvent.setPublishedAt(null);
        outboxEvent.setLastError(null);

        return outboxEvent;
    }

    private String createPaymentCreatedPayload(Payment payment, OutboxEvent outboxEvent) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", outboxEvent.getId());
        payload.put("eventType", outboxEvent.getEventType());
        payload.put("paymentId", payment.getId());
        payload.put("orderId", payment.getOrderId());
        payload.put("userId", payment.getUserId());
        payload.put("amount", payment.getAmount());
        payload.put("currency", payment.getCurrency());
        payload.put("status", payment.getStatus());

        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Failed to serialize payment outbox payload", exception);
        }
    }
}
