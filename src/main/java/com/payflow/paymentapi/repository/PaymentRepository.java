package com.payflow.paymentapi.repository;

import java.util.UUID;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.payflow.paymentapi.entity.Payment;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface PaymentRepository extends ReactiveCrudRepository<Payment, UUID> {

    Flux<Payment> findByUserId(UUID userId);

    Flux<Payment> findByOrderId(String orderId);

    Mono<Payment> findByIdempotencyKey(String idempotencyKey);
}
