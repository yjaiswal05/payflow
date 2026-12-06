package com.payflow.paymentapi.exception;

public class PaymentIdempotencyConflictException extends RuntimeException {

    public PaymentIdempotencyConflictException(String message) {
        super(message);
    }
}
