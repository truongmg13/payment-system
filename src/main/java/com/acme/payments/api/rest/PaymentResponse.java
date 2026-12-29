package com.acme.payments.api.rest;

import com.acme.payments.domain.model.Payment;

import java.time.Instant;
import java.util.List;

public record PaymentResponse(
        String id,
        String merchantId,
        long amountMinor,
        String currency,
        String status,
        String pspReference,
        String failureReason,
        long refundedMinor,
        List<RefundView> refunds,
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
                p.refundedMinor(),
                p.refunds().stream().map(RefundView::from).toList(),
                p.createdAt(),
                p.updatedAt()
        );
    }

}
