package com.acme.payments.application.port;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.RefundId;

/**
 * Outbound port to the payment service provider (PSP). Adapter must never throw for
 * business outcomes or network trouble: they translate everything into a result, and report
 * "no answer" (timeout, connection reset, 5xx) as {@code Unknown}, never as a failure
 *
 * <p>Every call carries an idempotency key that is derived from the payment id, so repeat
 * a call after an unknown outcome is safe: the PSP returns the original result instead of
 * charging twice.</p>
 */
public interface PaymentGateway {

    AuthorizationResult authorize(AuthorizationRequest request);

    CaptureResult capture(CaptureRequest request);

    CancelResult cancel(CancelRequest request);

    RefundResult refund(RefundRequest request);

    record AuthorizationRequest(PaymentId paymentId, Money amount, String idempotencyKey) {}

    sealed interface AuthorizationResult {
        record Approved(String pspReference) implements AuthorizationResult {}

        record Declined(String reason) implements AuthorizationResult {}

        /** No answer from the PSP: the authorization may or may not have happened. */
        record Unknown(String reason) implements AuthorizationResult {}
    }

    record CaptureRequest(PaymentId paymentId, String pspReference, Money amount, String idempotencyKey) {}

    sealed interface CaptureResult {
        record Captured() implements CaptureResult {}

        record Rejected(String reason) implements CaptureResult {}

        /** No answer from the PSP: the capture may or may not have happened */
        record Unknown(String reason) implements CaptureResult {}
    }

    record CancelRequest(PaymentId paymentId, String pspReference, Money amount, String idempotencyKey) {}

    sealed interface CancelResult {
        record Cancelled() implements CancelResult {}
        record Rejected(String reason) implements CancelResult {}
        /** no answer from PSP: the cancellation may or may not have happened */
        record Unknown(String reason) implements CancelResult {}
    }

    /** @param amount the amount of THIS refund, not of the payment */
    record RefundRequest(PaymentId paymentId, RefundId refundId, String pspReference,
                         Money amount, String idempotencyKey) {}

    sealed interface RefundResult {
        record Refunded() implements RefundResult {}
        record Rejected(String reason) implements RefundResult {}
        /** No answer from PSP: the money may or may not have been returned */
        record Unknown(String reason) implements RefundResult {}
    }

}
