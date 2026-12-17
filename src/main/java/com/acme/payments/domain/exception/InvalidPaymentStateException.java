package com.acme.payments.domain.exception;

import com.acme.payments.domain.model.PaymentStatus;

public class InvalidPaymentStateException extends DomainException {

    public InvalidPaymentStateException(PaymentStatus current, String attemptedAction) {
        super("Cannot %s a payment in status %s".formatted(attemptedAction, current));
    }

}
