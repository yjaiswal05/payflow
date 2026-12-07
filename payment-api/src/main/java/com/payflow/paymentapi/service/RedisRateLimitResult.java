package com.payflow.paymentapi.service;

public record RedisRateLimitResult(
        boolean allowed,
        long currentCount,
        long remainingRequests,
        long retryAfterSeconds
) {
}
