package com.acme.payments.application.exception;

import com.acme.payments.domain.PaymentId;

/** The PSP refused the capture. The payment stays AUTHORIZED */
public class PaymentCaptureRejectedException extends RuntimeException {

    public PaymentCaptureRejectedException(PaymentId id, String reason) {
        super("Capture of payment %s was rejected: %s".formatted(id, reason));
    }
}
