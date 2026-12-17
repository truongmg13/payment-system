package com.acme.payments.application.exception;

import com.acme.payments.domain.PaymentId;

/**
 * The PSP gave no answer, so the outcome of the operation is unknown. Repeating the operation
 * is safe because the PSP call is idempotent.
 */
public class PspUnavailableException extends RuntimeException {

    public PspUnavailableException(String operation, PaymentId id) {
        super("No answer from the PSP for %s of payment %s; the outcome is unknown, retry is safe"
                .formatted(operation, id));
    }
}
