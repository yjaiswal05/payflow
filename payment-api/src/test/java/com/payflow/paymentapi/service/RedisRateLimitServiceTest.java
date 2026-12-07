package com.payflow.paymentapi.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class RedisRateLimitServiceTest {

    @Test
    void firstRequestIsAllowed() {
        RedisRateLimitService service = serviceReturningCount(1L);

        StepVerifier.create(service.checkLimit("test:first", 60, 3))
                .assertNext(result -> {
                    assertTrue(result.allowed());
                    assertEquals(1L, result.currentCount());
                    assertEquals(2L, result.remainingRequests());
                    assertEquals(0L, result.retryAfterSeconds());
                })
                .verifyComplete();
    }

    @Test
    void requestsUpToLimitAreAllowed() {
        RedisRateLimitService service = serviceReturningCount(3L);

        StepVerifier.create(service.checkLimit("test:limit", 60, 3))
                .assertNext(result -> {
                    assertTrue(result.allowed());
                    assertEquals(3L, result.currentCount());
                    assertEquals(0L, result.remainingRequests());
                })
                .verifyComplete();
    }

    @Test
    void requestOverLimitIsRejected() {
        RedisRateLimitService service = serviceReturningCountAndTtl(4L, 60L);

        StepVerifier.create(service.checkLimit("test:over", 60, 3))
                .assertNext(result -> {
                    assertFalse(result.allowed());
                    assertEquals(4L, result.currentCount());
                    assertEquals(0L, result.remainingRequests());
                    assertEquals(60L, result.retryAfterSeconds());
                })
                .verifyComplete();
    }

    @Test
    void negativeTtlRetryAfterIsNeverNegative() {
        RedisRateLimitService service = serviceReturningCountAndTtl(4L, -2L);

        StepVerifier.create(service.checkLimit("test:negative-ttl", 60, 3))
                .assertNext(result -> {
                    assertFalse(result.allowed());
                    assertEquals(0L, result.retryAfterSeconds());
                })
                .verifyComplete();
    }

    @Test
    void remainingRequestsDecreaseWithCount() {
        RedisRateLimitService service = serviceReturningCount(2L);

        StepVerifier.create(service.checkLimit("test:remaining", 60, 5))
                .assertNext(result -> {
                    assertTrue(result.allowed());
                    assertEquals(2L, result.currentCount());
                    assertEquals(3L, result.remainingRequests());
                })
                .verifyComplete();
    }

    @Test
    void nullOrBlankKeyIsRejectedWithoutRedisExecution() {
        ReactiveStringRedisTemplate redisTemplate =
                Mockito.mock(ReactiveStringRedisTemplate.class);
        RedisRateLimitService service = new RedisRateLimitService(redisTemplate);

        StepVerifier.create(service.checkLimit(null, 60, 3))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();
        StepVerifier.create(service.checkLimit("   ", 60, 3))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();

        Mockito.verify(redisTemplate, Mockito.never())
                .execute(Mockito.any(RedisScript.class), Mockito.anyList(), Mockito.anyList());
    }

    @Test
    void zeroOrNegativeWindowIsRejectedWithoutRedisExecution() {
        ReactiveStringRedisTemplate redisTemplate =
                Mockito.mock(ReactiveStringRedisTemplate.class);
        RedisRateLimitService service = new RedisRateLimitService(redisTemplate);

        StepVerifier.create(service.checkLimit("test:window", 0, 3))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();
        StepVerifier.create(service.checkLimit("test:window", -1, 3))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();

        Mockito.verify(redisTemplate, Mockito.never())
                .execute(Mockito.any(RedisScript.class), Mockito.anyList(), Mockito.anyList());
    }

    @Test
    void zeroOrNegativeMaximumIsRejectedWithoutRedisExecution() {
        ReactiveStringRedisTemplate redisTemplate =
                Mockito.mock(ReactiveStringRedisTemplate.class);
        RedisRateLimitService service = new RedisRateLimitService(redisTemplate);

        StepVerifier.create(service.checkLimit("test:max", 60, 0))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();
        StepVerifier.create(service.checkLimit("test:max", 60, -1))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(IllegalArgumentException.class, error))
                .verify();

        Mockito.verify(redisTemplate, Mockito.never())
                .execute(Mockito.any(RedisScript.class), Mockito.anyList(), Mockito.anyList());
    }

    private RedisRateLimitService serviceReturningCount(long count) {
        return serviceReturningCountAndTtl(count, 60L);
    }

    private RedisRateLimitService serviceReturningCountAndTtl(long count, long ttl) {
        ReactiveStringRedisTemplate redisTemplate =
                Mockito.mock(ReactiveStringRedisTemplate.class);

        Mockito.when(redisTemplate.execute(
                        Mockito.any(RedisScript.class),
                        Mockito.anyList(),
                        Mockito.anyList()))
                .thenReturn(Flux.just(List.of(count, ttl)));

        return new RedisRateLimitService(redisTemplate);
    }
}
