package com.acme.payments.api.rest;

import com.acme.payments.domain.model.Payment;

import java.time.Instant;

public record PaymentResponse(
        String id,
        String merchantId,
        long amountMinor,
        String currency,
        String status,
        String pspReference,
        String failureReason,
        Instant createdAt,
        Instant updatedAt
) {

    static PaymentResponse from(Payment p) {
        return new PaymentResponse(
                p.id().toString(),
                p.merchantId(),
                p.amount().amountMinor(),
                p.amount().currency().getCurrencyCode(),
                p.status().name(),
                p.pspReference(),
                p.failureReason(),
                p.createdAt(),
                p.updatedAt()
        );
    }

}
