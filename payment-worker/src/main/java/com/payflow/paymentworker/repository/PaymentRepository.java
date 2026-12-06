package com.payflow.paymentworker.repository;

import java.util.UUID;

import com.payflow.paymentworker.entity.Payment;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

public interface PaymentRepository
        extends ReactiveCrudRepository<Payment, UUID> {
}
