package com.acme.payments.application.port;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;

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

}
