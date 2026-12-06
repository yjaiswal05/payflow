package com.payflow.paymentapi.repository;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.payflow.paymentapi.entity.OutboxEvent;
import com.payflow.paymentapi.entity.OutboxEventStatus;

import reactor.core.publisher.Flux;

public interface OutboxEventRepository
        extends ReactiveCrudRepository<OutboxEvent, UUID>, OutboxEventRepositoryCustom {

    Flux<OutboxEvent> findByStatus(OutboxEventStatus status);

    Flux<OutboxEvent> findByStatusAndNextAttemptAtLessThanEqual(
            OutboxEventStatus status,
            Instant nextAttemptAt
    );

    Flux<OutboxEvent> findByStatusAndNextAttemptAtIsNull(
            OutboxEventStatus status
    );
}
