package com.acme.payments.application.command;

import com.acme.payments.domain.model.Payment;

/** @param replayed true when the idempotency-key was already used and the stored payment is returned */
public record CreatePaymentResult(
        Payment payment,
        boolean replayed
) {
}
