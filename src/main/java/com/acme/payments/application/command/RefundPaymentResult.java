package com.acme.payments.application.command;

import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.Refund;

/**
 * @param payment the payment after the request, including this refund
 * @param refund SUCCEED, FAILED, or PENDING when the PSP gave no answer (repeat the request to resolve it)
 * @param replayed true when the Idempotency-Key had already been used for this refund
 */
public record RefundPaymentResult(Payment payment, Refund refund, boolean replayed) {
}
