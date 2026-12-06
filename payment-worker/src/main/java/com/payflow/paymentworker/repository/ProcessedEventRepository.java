package com.payflow.paymentworker.repository;

import java.util.UUID;

import com.payflow.paymentworker.entity.ProcessedEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface ProcessedEventRepository
        extends ReactiveCrudRepository<ProcessedEvent, UUID>, ProcessedEventRepositoryCustom {

    Mono<Boolean> existsByEventId(UUID eventId);
}
