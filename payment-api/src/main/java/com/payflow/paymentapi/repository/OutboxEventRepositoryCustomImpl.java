package com.payflow.paymentapi.repository;

import java.time.Instant;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.payflow.paymentapi.entity.OutboxEvent;
import com.payflow.paymentapi.entity.OutboxEventStatus;

import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class OutboxEventRepositoryCustomImpl implements OutboxEventRepositoryCustom {

    private static final String CLAIM_PENDING_EVENTS_SQL = """
            WITH eligible AS (
                SELECT id
                FROM outbox_events
                WHERE (
                    status = 'PENDING'
                    AND (next_attempt_at IS NULL OR next_attempt_at <= CURRENT_TIMESTAMP)
                ) OR (
                    status = 'PROCESSING'
                    AND updated_at <= CURRENT_TIMESTAMP - INTERVAL '2 minutes'
                )
                ORDER BY created_at ASC
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            ), claimed AS (
                UPDATE outbox_events AS event
                SET status = 'PROCESSING',
                    updated_at = CURRENT_TIMESTAMP,
                    attempts = attempts + 1,
                    version = version + 1
                FROM eligible
                WHERE event.id = eligible.id
                RETURNING event.*
            )
            SELECT id,
                   aggregate_id,
                   event_type,
                   payload,
                   status,
                   attempts,
                   created_at,
                   updated_at,
                   next_attempt_at,
                   published_at,
                   last_error,
                   version
            FROM claimed
            ORDER BY created_at ASC
            """;

    private static final String MARK_AS_PUBLISHED_SQL = """
            UPDATE outbox_events
            SET status = 'PUBLISHED',
                published_at = CURRENT_TIMESTAMP,
                next_attempt_at = NULL,
                last_error = NULL,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = :eventId
              AND status = 'PROCESSING'
            """;
    private static final String SCHEDULE_RETRY_SQL = """
            UPDATE outbox_events
            SET status = 'PENDING',
                last_error = :errorMessage,
                next_attempt_at = :nextAttemptAt,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = :eventId
              AND status = 'PROCESSING'
            """;
    private static final String MARK_AS_FAILED_SQL = """
            UPDATE outbox_events
            SET status = 'FAILED',
                last_error = :errorMessage,
                next_attempt_at = NULL,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = :eventId
              AND status = 'PROCESSING'
            """;


    private final DatabaseClient databaseClient;

    public OutboxEventRepositoryCustomImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<OutboxEvent> claimPendingEvents(int batchSize) {
        if (batchSize <= 0) {
            return Flux.error(
                    new IllegalArgumentException("Batch size must be greater than zero")
            );
        }

        return databaseClient.sql(CLAIM_PENDING_EVENTS_SQL)
                .bind("batchSize", batchSize)
                .map(this::mapOutboxEvent)
                .all();
    }

    private OutboxEvent mapOutboxEvent(Readable row) {
        OutboxEvent event = new OutboxEvent();
        event.setId(row.get("id", UUID.class));
        event.setAggregateId(row.get("aggregate_id", UUID.class));
        event.setEventType(row.get("event_type", String.class));
        event.setPayload(mapPayload(row));
        event.setStatus(OutboxEventStatus.valueOf(row.get("status", String.class)));
        event.setAttempts(row.get("attempts", Integer.class));
        event.setCreatedAt(row.get("created_at", Instant.class));
        event.setUpdatedAt(row.get("updated_at", Instant.class));
        event.setNextAttemptAt(row.get("next_attempt_at", Instant.class));
        event.setPublishedAt(row.get("published_at", Instant.class));
        event.setLastError(row.get("last_error", String.class));
        event.setVersion(row.get("version", Long.class));
        return event;
    }

    private Json mapPayload(Readable row) {
        Object payload = row.get("payload");
        if (payload instanceof Json json) {
            return json;
        }
        if (payload instanceof String json) {
            return Json.of(json);
        }
        if (payload != null) {
            return Json.of(payload.toString());
        }
        throw new IllegalStateException("Outbox event payload cannot be null");
    }

    @Override
    public Mono<Boolean> markAsPublished(UUID eventId) {
        if (eventId == null) {
            return Mono.error(new IllegalArgumentException("Event ID cannot be null"));
        }

        return databaseClient.sql(MARK_AS_PUBLISHED_SQL)
                .bind("eventId", eventId)
                .fetch()
                .rowsUpdated()
                .map(updatedRows -> updatedRows == 1L);
    }

    @Override
    public Mono<Boolean> scheduleRetry(UUID eventId, String errorMessage, Instant nextAttemptAt) {
        if (eventId == null) {
            return Mono.error(new IllegalArgumentException("Event ID cannot be null"));
        }
        if (errorMessage == null || errorMessage.isBlank()) {
            return Mono.error(new IllegalArgumentException("Error message cannot be null or blank"));
        }
        if (nextAttemptAt == null) {
            return Mono.error(new IllegalArgumentException("Next attempt time cannot be null"));
        }

        return databaseClient.sql(SCHEDULE_RETRY_SQL)
                .bind("eventId", eventId)
                .bind("errorMessage", errorMessage)
                .bind("nextAttemptAt", nextAttemptAt)
                .fetch()
                .rowsUpdated()
                .map(updatedRows -> updatedRows == 1L);
    }

    @Override
    public Mono<Boolean> markAsFailed(UUID eventId, String errorMessage) {
        if (eventId == null) {
            return Mono.error(new IllegalArgumentException("Event ID cannot be null"));
        }
        if (errorMessage == null || errorMessage.isBlank()) {
            return Mono.error(new IllegalArgumentException("Error message cannot be null or blank"));
        }

        return databaseClient.sql(MARK_AS_FAILED_SQL)
                .bind("eventId", eventId)
                .bind("errorMessage", errorMessage)
                .fetch()
                .rowsUpdated()
                .map(updatedRows -> updatedRows == 1L);
    }
}
