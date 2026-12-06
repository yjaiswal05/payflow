package com.payflow.paymentapi.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.payflow.paymentapi.entity.PaymentStatus;

public record PaymentResponse(
        UUID id,
        String orderId,
        UUID userId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        Instant createdAt
) {
}
