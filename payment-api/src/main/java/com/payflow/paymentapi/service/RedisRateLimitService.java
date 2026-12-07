package com.payflow.paymentapi.service;

import java.util.Collections;
import java.util.List;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class RedisRateLimitService {

    private static final String LUA_SCRIPT = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('TTL', KEYS[1])
            return { current, ttl }
            """;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final RedisScript<List> incrementScript;

    public RedisRateLimitService(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.incrementScript = new DefaultRedisScript<>(LUA_SCRIPT, List.class);
    }

    public Mono<RedisRateLimitResult> checkLimit(
            String key,
            long windowDurationSeconds,
            long maximumAllowedRequests) {
        if (key == null || key.isBlank()) {
            return Mono.error(new IllegalArgumentException("Redis key must not be blank"));
        }
        if (windowDurationSeconds <= 0) {
            return Mono.error(new IllegalArgumentException("Window duration must be greater than zero"));
        }
        if (maximumAllowedRequests <= 0) {
            return Mono.error(new IllegalArgumentException("Maximum allowed requests must be greater than zero"));
        }

        return redisTemplate.execute(
                        incrementScript,
                        Collections.singletonList(key),
                        Collections.singletonList(String.valueOf(windowDurationSeconds)))
                .next()
                .map(result -> {
                    long currentCount = ((Number) result.get(0)).longValue();
                    long ttl = ((Number) result.get(1)).longValue();
                    return buildResult(
                            currentCount,
                            maximumAllowedRequests,
                            ttl);
                });
    }

    private RedisRateLimitResult buildResult(
            long currentCount,
            long maximumAllowedRequests,
            long ttl) {
        boolean allowed = currentCount <= maximumAllowedRequests;
        long remaining = Math.max(0L, maximumAllowedRequests - currentCount);
        long retryAfterSeconds = allowed
                ? 0L
                : Math.max(0L, ttl);

        return new RedisRateLimitResult(
                allowed,
                currentCount,
                remaining,
                retryAfterSeconds);
    }
}
