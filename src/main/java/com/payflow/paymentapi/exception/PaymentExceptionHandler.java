package com.payflow.paymentapi.exception;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import reactor.core.publisher.Mono;

@RestControllerAdvice
public class PaymentExceptionHandler {

    @ExceptionHandler(PaymentIdempotencyConflictException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handlePaymentIdempotencyConflict(
            PaymentIdempotencyConflictException exception) {
        Map<String, Object> body = Map.of(
                "status", HttpStatus.CONFLICT.value(),
                "error", "Conflict",
                "message", exception.getMessage()
        );

        return Mono.just(ResponseEntity.status(HttpStatus.CONFLICT).body(body));
    }
}
