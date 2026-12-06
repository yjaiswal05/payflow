package com.payflow.paymentworker.event;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentEvent(
        UUID eventId,
        String eventType,
        UUID paymentId,
        String orderId,
        UUID userId,
        BigDecimal amount,
        String currency,
        String status
) {
}
