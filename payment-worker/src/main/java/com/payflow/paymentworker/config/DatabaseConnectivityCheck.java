package com.payflow.paymentworker.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class DatabaseConnectivityCheck {

    private static final Logger log = LoggerFactory.getLogger(DatabaseConnectivityCheck.class);

    private final DatabaseClient databaseClient;

    public DatabaseConnectivityCheck(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @EventListener(ApplicationReadyEvent.class)
    public Mono<Void> checkDatabaseConnectivity() {
        return databaseClient.sql("SELECT 1")
                .fetch()
                .one()
                .doOnSuccess(result -> log.info("PostgreSQL R2DBC connectivity check succeeded (SELECT 1)"))
                .doOnError(exception -> log.error("PostgreSQL R2DBC connectivity check failed", exception))
                .then();
    }
}
