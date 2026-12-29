package com.acme.payments.api.rest;

import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.Refund;

import java.time.Instant;

/** Answer to a refund request: the refund plus where the payment stands now */
public record RefundResponse(String id, String paymentId, long amountMinor, String status,
                             String failureReason, String paymentStatus, long refundedMinor,
                             Instant createdAt, Instant updatedAt) {

    static RefundResponse from(Payment payment, Refund refund) {
        return new RefundResponse(refund.id().toString(), payment.id().toString(), refund.amountMinor(),
                refund.status().name(), refund.failureReason(), payment.status().name(),
                payment.refundedMinor(), refund.createdAt(), refund.updatedAt());
    }

}
