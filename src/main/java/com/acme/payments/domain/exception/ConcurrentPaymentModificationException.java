package com.acme.payments.domain.exception;

import com.acme.payments.domain.PaymentId;

public class ConcurrentPaymentModificationException extends DomainException {

    public ConcurrentPaymentModificationException(PaymentId id) {
        super("Payment %s was modified concurrently".formatted(id));
    }

    public ConcurrentPaymentModificationException(PaymentId id, Throwable cause) {
        this(id);
        initCause(cause);
    }
}
