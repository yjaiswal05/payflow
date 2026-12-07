package com.payflow.paymentapi.service;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.test.StepVerifier;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "security.jwt.secret=01234567890123456789012345678901",
        "spring.data.redis.host=${REDIS_HOST:localhost}",
        "spring.data.redis.port=${REDIS_PORT:6379}"
})
class RedisRateLimitIntegrationTest {

    @Autowired
    private RedisRateLimitService redisRateLimitService;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    private final String key = "rate-limit:test:" + UUID.randomUUID();

    @AfterEach
    void cleanUpTestKey() {
        StepVerifier.create(redisTemplate.delete(key).then())
                .verifyComplete();
    }

    @Test
    void consecutiveRequestsIncrementCounterAndEnforceLimit() {
        StepVerifier.create(redisRateLimitService.checkLimit(key, 60, 3))
                .assertNext(result -> {
                    org.junit.jupiter.api.Assertions.assertTrue(result.allowed());
                    org.junit.jupiter.api.Assertions.assertEquals(1L, result.currentCount());
                    org.junit.jupiter.api.Assertions.assertEquals(2L, result.remainingRequests());
                    org.junit.jupiter.api.Assertions.assertEquals(0L, result.retryAfterSeconds());
                })
                .verifyComplete();

        StepVerifier.create(redisTemplate.getExpire(key))
                .assertNext(ttl -> org.junit.jupiter.api.Assertions.assertTrue(
                        ttl != null && ttl.compareTo(Duration.ZERO) > 0,
                        "Redis TTL should be positive after the first request"))
                .verifyComplete();

        StepVerifier.create(redisRateLimitService.checkLimit(key, 60, 3))
                .assertNext(result -> {
                    org.junit.jupiter.api.Assertions.assertTrue(result.allowed());
                    org.junit.jupiter.api.Assertions.assertEquals(2L, result.currentCount());
                    org.junit.jupiter.api.Assertions.assertEquals(1L, result.remainingRequests());
                })
                .verifyComplete();

        StepVerifier.create(redisRateLimitService.checkLimit(key, 60, 3))
                .assertNext(result -> {
                    org.junit.jupiter.api.Assertions.assertTrue(result.allowed());
                    org.junit.jupiter.api.Assertions.assertEquals(3L, result.currentCount());
                    org.junit.jupiter.api.Assertions.assertEquals(0L, result.remainingRequests());
                })
                .verifyComplete();

        StepVerifier.create(redisRateLimitService.checkLimit(key, 60, 3))
                .assertNext(result -> {
                    org.junit.jupiter.api.Assertions.assertFalse(result.allowed());
                    org.junit.jupiter.api.Assertions.assertEquals(4L, result.currentCount());
                    org.junit.jupiter.api.Assertions.assertEquals(0L, result.remainingRequests());
                    org.junit.jupiter.api.Assertions.assertTrue(result.retryAfterSeconds() > 0L);
                })
                .verifyComplete();
    }
}
