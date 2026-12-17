package com.acme.payments.application.port;

import com.acme.payments.domain.PaymentId;

import java.time.Instant;

public record IdempotencyRecord(
        String merchantId,
        String idempotencyKey,
        String requestHash,
        PaymentId paymentId,
        Instant createdAt
) {
}
