package com.acme.payments.domain.model;

import com.acme.payments.domain.PaymentId;

import java.time.Instant;

public sealed interface PaymentEvent {

    PaymentId paymentId();

    Instant occurredAt();

    record PaymentCreated(PaymentId paymentId, String merchantId, Money amount, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentAuthorized(PaymentId paymentId, String pspReference, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentAuthorizationFailed(PaymentId paymentId, String reason, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentOutcomeUncertain(PaymentId paymentId, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentCaptured(PaymentId paymentId, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentVoided(PaymentId paymentId, Instant occurredAt)
            implements PaymentEvent {}

    record RefundRequested(PaymentId paymentId, RefundId refundId, long amountMinor, Instant occurredAt)
            implements PaymentEvent {}

    record PaymentRefunded(PaymentId paymentId, RefundId refundId, long amountMinor, long totalRefundedMinor, Instant occurredAt)
            implements PaymentEvent {}

    record RefundFailed(PaymentId paymentId, RefundId refundId, String reason, Instant occurredAt)
            implements PaymentEvent {}

}
