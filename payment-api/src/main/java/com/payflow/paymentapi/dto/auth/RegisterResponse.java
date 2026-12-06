package com.payflow.paymentapi.dto.auth;

import java.time.Instant;
import java.util.UUID;

public record RegisterResponse(
        UUID id,
        String email,
        Instant createdAt
) {
}
