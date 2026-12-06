package com.payflow.paymentworker.repository;

import java.time.Instant;
import java.util.UUID;

import reactor.core.publisher.Mono;

public interface ProcessedEventRepositoryCustom {

    Mono<Boolean> claimEvent(
            UUID eventId,
            UUID paymentId,
            String eventType,
            Instant processedAt);
}
