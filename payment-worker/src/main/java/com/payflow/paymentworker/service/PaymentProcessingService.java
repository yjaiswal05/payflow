package com.payflow.paymentworker.service;

import java.time.Instant;
import java.util.Objects;

import com.payflow.paymentworker.entity.Payment;
import com.payflow.paymentworker.entity.PaymentStatus;
import com.payflow.paymentworker.entity.ProcessedEvent;
import com.payflow.paymentworker.event.PaymentEvent;
import com.payflow.paymentworker.repository.PaymentRepository;
import com.payflow.paymentworker.repository.ProcessedEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Service
public class PaymentProcessingService {

    private final PaymentRepository paymentRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final TransactionalOperator transactionalOperator;

    public PaymentProcessingService(
            PaymentRepository paymentRepository,
            ProcessedEventRepository processedEventRepository,
            TransactionalOperator transactionalOperator) {
        this.paymentRepository = paymentRepository;
        this.processedEventRepository = processedEventRepository;
        this.transactionalOperator = transactionalOperator;
    }

    public Mono<ProcessedEvent> process(PaymentEvent event) {
        Instant processedAt = Instant.now();

        Mono<ProcessedEvent> processing = processedEventRepository.claimEvent(
                        event.eventId(),
                        event.paymentId(),
                        event.eventType(),
                        processedAt)
                .flatMap(claimed -> {
                    if (!claimed) {
                        return Mono.empty();
                    }

                    return paymentRepository.findById(event.paymentId())
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "Payment does not exist for paymentId: " + event.paymentId())))
                            .flatMap(payment -> validateAndProcess(event, payment, processedAt));
                });

        return transactionalOperator.transactional(processing);
    }

    private Mono<ProcessedEvent> validateAndProcess(
            PaymentEvent event,
            Payment payment,
            Instant processedAt) {
        String mismatch = findMismatch(event, payment);
        if (mismatch != null) {
            return Mono.error(new IllegalStateException(mismatch));
        }

        if (payment.getStatus() != PaymentStatus.PENDING) {
            return Mono.error(new IllegalStateException(
                    "Payment " + payment.getId()
                            + " cannot be processed because status is "
                            + payment.getStatus()
                            + "; only PENDING payments are processed"));
        }

        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setUpdatedAt(Instant.now());

        ProcessedEvent processedEvent = new ProcessedEvent(
                event.eventId(),
                event.paymentId(),
                event.eventType(),
                processedAt);

        return paymentRepository.save(payment).thenReturn(processedEvent);
    }

    private String findMismatch(PaymentEvent event, Payment payment) {
        if (!Objects.equals(payment.getId(), event.paymentId())) {
            return "Payment ID mismatch: event=" + event.paymentId()
                    + ", payment=" + payment.getId();
        }
        if (!Objects.equals(payment.getOrderId(), event.orderId())) {
            return "Order ID mismatch for payment " + payment.getId();
        }
        if (!Objects.equals(payment.getUserId(), event.userId())) {
            return "User ID mismatch for payment " + payment.getId();
        }
        if (payment.getAmount() == null
                || event.amount() == null
                || payment.getAmount().compareTo(event.amount()) != 0) {
            return "Amount mismatch for payment " + payment.getId();
        }
        if (!Objects.equals(payment.getCurrency(), event.currency())) {
            return "Currency mismatch for payment " + payment.getId();
        }
        return null;
    }
}
