package com.payflow.paymentapi;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.test.StepVerifier;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "security.jwt.secret=01234567890123456789012345678901"
})
class RedisConnectivityTest {

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    private final String key = "redis-connectivity:test:" + UUID.randomUUID();

    @AfterEach
    void deleteTemporaryKey() {
        StepVerifier.create(redisTemplate.delete(key).then())
                .verifyComplete();
    }

    @Test
    void reactiveRedisWriteAndReadSucceeds() {
        String value = "value-" + UUID.randomUUID();

        StepVerifier.create(redisTemplate.opsForValue().set(key, value)
                        .then(redisTemplate.opsForValue().get(key)))
                .expectNext(value)
                .verifyComplete();
    }
}
