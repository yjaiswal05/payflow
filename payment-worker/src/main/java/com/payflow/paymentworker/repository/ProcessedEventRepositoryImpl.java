package com.payflow.paymentworker.repository;

import java.time.Instant;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

public class ProcessedEventRepositoryImpl implements ProcessedEventRepositoryCustom {

    private final DatabaseClient databaseClient;

    public ProcessedEventRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Mono<Boolean> claimEvent(
            UUID eventId,
            UUID paymentId,
            String eventType,
            Instant processedAt) {
        return databaseClient.sql("""
                        INSERT INTO processed_events
                            (event_id, payment_id, event_type, processed_at)
                        VALUES
                            (:eventId, :paymentId, :eventType, :processedAt)
                        ON CONFLICT (event_id) DO NOTHING
                        RETURNING event_id
                        """)
                .bind("eventId", eventId)
                .bind("paymentId", paymentId)
                .bind("eventType", eventType)
                .bind("processedAt", processedAt)
                .map((row, metadata) -> row.get("event_id", UUID.class))
                .one()
                .map(claimedEventId -> Boolean.TRUE)
                .defaultIfEmpty(Boolean.FALSE);
    }
}
