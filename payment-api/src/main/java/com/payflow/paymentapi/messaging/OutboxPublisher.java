package com.payflow.paymentapi.messaging;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.payflow.paymentapi.entity.OutboxEvent;
import com.payflow.paymentapi.repository.OutboxEventRepository;

import reactor.core.publisher.Mono;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final PaymentEventProducer paymentEventProducer;
    private final AtomicBoolean executionActive = new AtomicBoolean(false);

    // Retry policy constants
    private static final int MAX_ATTEMPTS = 5;
    private static final int BASE_RETRY_DELAY_SECONDS = 5;
    private static final int MAX_RETRY_DELAY_SECONDS = 300;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            PaymentEventProducer paymentEventProducer) {
        this.outboxEventRepository = outboxEventRepository;
        this.paymentEventProducer = paymentEventProducer;
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void publishPendingEvents() {
        if (!executionActive.compareAndSet(false, true)) {
            log.debug("Skipping overlapping outbox publisher execution");
            return;
        }

        log.info("Polling for pending outbox events");

        outboxEventRepository.claimPendingEvents(10)
                .flatMap(this::publishEvent, 1)
                .then()
                .doOnSuccess(ignored -> log.debug("Finished current outbox polling execution"))
                .doFinally(signalType -> executionActive.set(false))
                .doOnError(error -> log.error("Outbox polling execution failed", error))
                .toFuture();
    }

    Mono<Void> publishEvent(OutboxEvent event) {
        final String payload;
        try {
            payload = event.getPayload().asString();
        } catch (RuntimeException error) {
            log.error(
                    "Failed to read payload for outbox event id={}, aggregateId={}, eventType={}",
                    event.getId(), event.getAggregateId(), event.getEventType(), error);

            String errorMessage = error.getMessage();
            if (errorMessage == null || errorMessage.isBlank()) {
                errorMessage = "Unreadable outbox payload: " + error.getClass().getSimpleName();
            } else {
                errorMessage = "Unreadable outbox payload: " + errorMessage;
            }

            return outboxEventRepository.markAsFailed(event.getId(), errorMessage)
                    .flatMap(markedFailed -> {
                        if (markedFailed) {
                            log.error(
                                    "Marked outbox event FAILED due to unreadable payload id={}, aggregateId={}, eventType={}",
                                    event.getId(), event.getAggregateId(), event.getEventType());
                        } else {
                            log.error(
                                    "Failed to mark outbox event FAILED due to unreadable payload; database update affected no event id={}, aggregateId={}, eventType={}",
                                    event.getId(), event.getAggregateId(), event.getEventType());
                        }
                        return Mono.<Void>empty();
                    })
                    .onErrorResume(databaseError -> {
                        log.error(
                                "Database error while marking unreadable-payload outbox event FAILED id={}, aggregateId={}, eventType={}",
                                event.getId(), event.getAggregateId(), event.getEventType(), databaseError);
                        return Mono.<Void>empty();
                    });
        }

        Mono<Boolean> kafkaPublished = paymentEventProducer
                .publishPaymentEvent(event.getAggregateId(), payload)
                .thenReturn(true)
                .onErrorResume(error ->
                        handleKafkaPublishFailure(event, error).thenReturn(false));

        return kafkaPublished.flatMap(published -> {
            if (!published) {
                return Mono.empty();
            }

            return outboxEventRepository.markAsPublished(event.getId())
                    .flatMap(markedPublished -> {
                        if (!markedPublished) {
                            IllegalStateException error = new IllegalStateException(
                                    "Outbox event was not marked PUBLISHED: id=" + event.getId());
                            log.error(
                                    "Kafka publish succeeded but outbox event was not marked PUBLISHED: id={}, aggregateId={}, eventType={}",
                                    event.getId(), event.getAggregateId(), event.getEventType(), error);
                            return Mono.error(error);
                        }

                        log.info(
                                "Successfully published and marked PUBLISHED outbox event id={}, aggregateId={}, eventType={}",
                                event.getId(), event.getAggregateId(), event.getEventType());
                        return Mono.<Void>empty();
                    })
                    .doOnError(error -> log.error(
                            "Failed to mark outbox event PUBLISHED after Kafka success: id={}, aggregateId={}, eventType={}",
                            event.getId(), event.getAggregateId(), event.getEventType(), error));
        });
    }

    private Mono<Void> handleKafkaPublishFailure(OutboxEvent event, Throwable error) {
        String errorMessage = error.getMessage();
        if (errorMessage == null || errorMessage.isBlank()) {
            errorMessage = error.getClass().getSimpleName();
        }

        log.error(
                "Failed to publish outbox event id={}, aggregateId={}, eventType={}",
                event.getId(), event.getAggregateId(), event.getEventType(), error);

        Integer attempts = event.getAttempts();
        if (attempts == null || attempts <= 0) {
            log.error(
                    "Cannot handle Kafka publish failure for outbox event with invalid attempts: id={}, aggregateId={}, attempts={}",
                    event.getId(), event.getAggregateId(), attempts);
            return Mono.empty();
        }

        int currentAttempts = attempts;

        if (currentAttempts < MAX_ATTEMPTS) {
            Duration delay = calculateRetryDelay(currentAttempts);
            Instant nextAttemptAt = Instant.now().plus(delay);

            return outboxEventRepository.scheduleRetry(
                            event.getId(), errorMessage, nextAttemptAt)
                    .flatMap(scheduled -> {
                        if (scheduled) {
                            log.info(
                                    "Retry scheduled for outbox event id={}, aggregateId={}, nextAttemptAt={}, attempts={}",
                                    event.getId(), event.getAggregateId(), nextAttemptAt,
                                    currentAttempts);
                        } else {
                            log.error(
                                    "Failed to schedule retry for outbox event id={}, aggregateId={}",
                                    event.getId(), event.getAggregateId());
                        }
                        return Mono.<Void>empty();
                    })
                    .onErrorResume(repositoryError -> {
                        log.error(
                                "Database error while scheduling retry for outbox event id={}, aggregateId={}",
                                event.getId(), event.getAggregateId(), repositoryError);
                        return Mono.<Void>empty();
                    });
        }

        return outboxEventRepository.markAsFailed(event.getId(), errorMessage)
                .flatMap(markedFailed -> {
                    if (markedFailed) {
                        log.error(
                                "Marked outbox event FAILED after maximum attempts id={}, aggregateId={}, attempts={}",
                                event.getId(), event.getAggregateId(), currentAttempts);
                    } else {
                        log.error(
                                "Failed to mark outbox event FAILED id={}, aggregateId={}, attempts={}",
                                event.getId(), event.getAggregateId(), currentAttempts);
                    }
                    return Mono.<Void>empty();
                })
                .onErrorResume(repositoryError -> {
                    log.error(
                            "Database error while marking outbox event FAILED id={}, aggregateId={}",
                            event.getId(), event.getAggregateId(), repositoryError);
                    return Mono.<Void>empty();
                });
    }

    private Duration calculateRetryDelay(int attempts) {
        if (attempts <= 0) {
            throw new IllegalArgumentException("Attempts must be greater than zero");
        }

        long delaySeconds = BASE_RETRY_DELAY_SECONDS;

        for (int exponent = 1; exponent < attempts; exponent++) {
            if (delaySeconds >= MAX_RETRY_DELAY_SECONDS
                    || delaySeconds > MAX_RETRY_DELAY_SECONDS / 2) {
                delaySeconds = MAX_RETRY_DELAY_SECONDS;
                break;
            }
            delaySeconds *= 2;
        }

        delaySeconds = Math.min(delaySeconds, MAX_RETRY_DELAY_SECONDS);
        return Duration.ofSeconds(delaySeconds);
    }
}
