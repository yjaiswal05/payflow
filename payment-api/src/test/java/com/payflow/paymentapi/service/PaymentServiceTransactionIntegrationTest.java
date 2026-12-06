package com.payflow.paymentapi.service;

import java.math.BigDecimal;
import java.util.UUID;

import com.payflow.paymentapi.repository.OutboxEventRepository;
import com.payflow.paymentapi.repository.PaymentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "security.jwt.secret=01234567890123456789012345678901"
})
class PaymentServiceTransactionIntegrationTest {

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private DatabaseClient databaseClient;

    private String idempotencyKey;
    private String orderId;
    private String triggerName;
    private String functionName;

    @BeforeEach
    void initializeTestData() {
        idempotencyKey = "transaction-test-key-" + UUID.randomUUID();
        orderId = "transaction-test-order-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().replace("-", "");
        triggerName = "test_fail_outbox_insert_" + suffix;
        functionName = "test_fail_outbox_insert_function_" + suffix;
    }

    @AfterEach
    void cleanUpTestData() {
        String dropTrigger = "DROP TRIGGER IF EXISTS " + triggerName + " ON outbox_events";
        String dropFunction = "DROP FUNCTION IF EXISTS " + functionName + "()";

        Mono<Void> cleanup = databaseClient.sql(dropTrigger)
                .fetch()
                .rowsUpdated()
                .then(databaseClient.sql(dropFunction)
                        .fetch()
                        .rowsUpdated())
                .then(databaseClient.sql("""
                        DELETE FROM outbox_events
                        WHERE payload ->> 'orderId' = :orderId
                        """)
                        .bind("orderId", orderId)
                        .fetch()
                        .rowsUpdated())
                .then(databaseClient.sql("DELETE FROM payments WHERE idempotency_key = :idempotencyKey")
                        .bind("idempotencyKey", idempotencyKey)
                        .fetch()
                        .rowsUpdated())
                .then();

        StepVerifier.create(cleanup).verifyComplete();
    }

    @Test
    void paymentInsertRollsBackWhenOutboxInsertFails() {
        String createFunction = """
                CREATE OR REPLACE FUNCTION %s()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    RAISE EXCEPTION 'Forced outbox insert failure for transaction test';
                END;
                $$
                """.formatted(functionName);

        String createTrigger = """
                CREATE TRIGGER %s
                BEFORE INSERT ON outbox_events
                FOR EACH ROW
                EXECUTE FUNCTION %s()
                """.formatted(triggerName, functionName);

        StepVerifier.create(databaseClient.sql(createFunction)
                        .fetch()
                        .rowsUpdated()
                        .then(databaseClient.sql(createTrigger)
                                .fetch()
                                .rowsUpdated())
                        .then())
                .verifyComplete();

        UUID userId = UUID.randomUUID();
        BigDecimal amount = new BigDecimal("250.75");

        StepVerifier.create(paymentService.createPayment(
                        orderId,
                        userId,
                        amount,
                        "USD",
                        idempotencyKey))
                .expectErrorMatches(error ->
                        error.getMessage() != null && error.getMessage()
                                .contains("Forced outbox insert failure for transaction test"))
                .verify();

        StepVerifier.create(paymentRepository.findByIdempotencyKey(idempotencyKey))
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS event_count
                        FROM outbox_events
                        WHERE payload ->> 'orderId' = :orderId
                        """)
                        .bind("orderId", orderId)
                        .map((row, metadata) -> row.get("event_count", Long.class))
                        .one())
                .assertNext(count -> org.junit.jupiter.api.Assertions.assertEquals(0L, count))
                .verifyComplete();
    }

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateOnlyOnePaymentAndOutboxEvent() {
        UUID userId = UUID.randomUUID();
        BigDecimal amount = new BigDecimal("125.50");

        Mono<com.payflow.paymentapi.entity.Payment> firstRequest =
                paymentService.createPayment(orderId, userId, amount, "USD", idempotencyKey);
        Mono<com.payflow.paymentapi.entity.Payment> secondRequest =
                paymentService.createPayment(orderId, userId, amount, "USD", idempotencyKey);

        StepVerifier.create(Mono.zip(firstRequest, secondRequest))
                .assertNext(tuple -> {
                    org.junit.jupiter.api.Assertions.assertEquals(
                            tuple.getT1().getId(),
                            tuple.getT2().getId());
                })
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS payment_count
                        FROM payments
                        WHERE idempotency_key = :idempotencyKey
                        """)
                        .bind("idempotencyKey", idempotencyKey)
                        .map((row, metadata) -> row.get("payment_count", Long.class))
                        .one())
                .assertNext(count -> org.junit.jupiter.api.Assertions.assertEquals(1L, count))
                .verifyComplete();

        StepVerifier.create(databaseClient.sql("""
                        SELECT COUNT(*) AS event_count
                        FROM outbox_events
                        WHERE payload ->> 'orderId' = :orderId
                        """)
                        .bind("orderId", orderId)
                        .map((row, metadata) -> row.get("event_count", Long.class))
                        .one())
                .assertNext(count -> org.junit.jupiter.api.Assertions.assertEquals(1L, count))
                .verifyComplete();
    }
}
