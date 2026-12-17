package com.acme.payments.application.exception;

import com.acme.payments.domain.PaymentId;

/** Lost a race: another request stored the same (merchant, idempotency-key) first. */
public class PaymentCaptureRejectedException extends RuntimeException {

    public PaymentCaptureRejectedException(PaymentId id) {
        super("Payment %s not found".formatted(id));
    }
}
