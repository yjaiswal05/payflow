package com.payflow.paymentapi.repository;

import java.time.Instant;
import java.util.UUID;

import com.payflow.paymentapi.entity.OutboxEvent;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OutboxEventRepositoryCustom {

    Flux<OutboxEvent> claimPendingEvents(int batchSize);

    Mono<Boolean> markAsPublished(UUID eventId);

    Mono<Boolean> scheduleRetry(UUID eventId, String errorMessage, Instant nextAttemptAt);

    Mono<Boolean> markAsFailed(UUID eventId, String errorMessage);
}
