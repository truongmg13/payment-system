package com.acme.payments.api.rest;

import com.acme.payments.domain.model.Refund;

import java.time.Instant;

/** One refund as listed inside a payment */
public record RefundView(String id, long amountMinor, String status, String failureReason,
                         Instant createdAt, Instant updatedAt) {

    static RefundView from(Refund r) {
        return new RefundView(r.id().toString(), r.amountMinor(), r.status().name(),
                r.failureReason(), r.createdAt(), r.updatedAt());
    }

}
