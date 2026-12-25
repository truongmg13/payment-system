package com.acme.payments.domain.model.port;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Payment;

import java.util.Optional;

/** Outbound port: how the domain loads and stores {@link com.acme.payments.domain.model.Payment} */
public interface PaymentRepository {

    Optional<Payment> findById(PaymentId id);

    /** The payment that holds the refund created with this (merchant, Idempotency-Key), if any */
    Optional<Payment> findByRefundKey(String merchantId, String idempotencyKey);

    /**
     * Inserts a new payment or updates an existing one, and atomically records the domain
     * events the aggregate has collected ({@link Payment#pullEvents()}) for publication.
     * Must be called inside a transaction.
     *
     * @throws com.acme.payments.domain.exception.ConcurrentPaymentModificationException
     * if the stored payment changed since it was loaded (optimistic locking).
     * Caller must reload the payment before saving it again.
     */
    void save(Payment payment);

}
