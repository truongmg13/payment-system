package com.acme.payments.application.exception;

import com.acme.payments.domain.PaymentId;

/** The PSP refused the operation ("capture", "void"). The payment keeps its status */
public class PspRejectedException extends RuntimeException {

    private final String operation;

    public PspRejectedException(String operation, PaymentId id, String reason) {
        super("The PSP rejected the %s of payment %s: %s".formatted(operation, id, reason));
        this.operation = operation;
    }

    public String operation() { return operation; }
}
