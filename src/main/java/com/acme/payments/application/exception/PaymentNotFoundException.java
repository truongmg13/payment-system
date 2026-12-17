package com.acme.payments.application.exception;

import com.acme.payments.domain.PaymentId;

/** Lost a race: another request stored the same (merchant, idempotency-key) first. */
public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(PaymentId id) {
        super("Payment %s not found".formatted(id));
    }
}
