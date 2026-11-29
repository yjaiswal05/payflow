package com.payflow.paymentapi.service;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.payflow.paymentapi.entity.Payment;
import com.payflow.paymentapi.exception.PaymentIdempotencyConflictException;
import com.payflow.paymentapi.repository.PaymentRepository;

import reactor.core.publisher.Mono;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;

    public PaymentService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    public Mono<Payment> createPayment(
            String orderId,
            UUID userId,
            BigDecimal amount,
            String currency,
            String idempotencyKey) {
        return paymentRepository.findByIdempotencyKey(idempotencyKey)
                .flatMap(existingPayment -> resolveExistingPayment(
                        existingPayment, orderId, userId, amount, currency, idempotencyKey))
                .switchIfEmpty(Mono.defer(() -> {
                    Payment payment = new Payment(
                            orderId, userId, amount, currency, idempotencyKey);

                    return paymentRepository.save(payment)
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
}
