package com.acme.payments.application.command;

import com.acme.payments.domain.PaymentId;

public record RefundPaymentCommand(String merchantId, PaymentId paymentId, String idempotencyKey, long amountMinor) {
}
