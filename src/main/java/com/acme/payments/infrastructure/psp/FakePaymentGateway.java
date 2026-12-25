package com.acme.payments.infrastructure.psp;

import com.acme.payments.application.port.PaymentGateway;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-in for a real PSP, for development and tests. It behaves like a real one in
 * the way that matters here: it is idempotent per idempotency key, so a repeated call returns
 * the first result and never "charges" twice
 *
 * <p>The amount selects a scenario, like the magic card numbers of real PSP sandboxes:</p>
 * <ul>
 *     <li>{@value #DECLINED_AMOUNT}: authorization declined</li>
 *     <li>{@value #AUTH_TIMEOUT_AMOUNT}: authorization is processed, but the first response is lost</li>
 *     <li>{@value #CAPTURE_REJECTED_AMOUNT}: capture rejected</li>
 *     <li>{@value #CAPTURE_TIMEOUT_AMOUNT}: capture is processed, but the first response is lost</li>
 *     <li>anything else: success</li>
 * </ul>
 */
@Component
class FakePaymentGateway implements PaymentGateway {

    static final long DECLINED_AMOUNT = 666;
    static final long AUTH_TIMEOUT_AMOUNT = 408;
    static final long CAPTURE_REJECTED_AMOUNT = 403;
    static final long CAPTURE_TIMEOUT_AMOUNT = 504;
    static final long VOID_REJECTED_AMOUNT = 409;
    static final long VOID_TIMEOUT_AMOUNT = 524;
    static final long REFUND_REJECTED_AMOUNT = 403;
    static final long REFUND_TIMEOUT_AMOUNT = 504;

    private final Map<String, AuthorizationResult> authorizations = new ConcurrentHashMap<>();
    private final Map<String, CaptureResult> captures = new ConcurrentHashMap<>();
    private final Map<String, CancelResult> cancellations = new ConcurrentHashMap<>();
    private final Map<String, RefundResult> refunds = new ConcurrentHashMap<>();
    private final Set<String> responseAlreadyLost = ConcurrentHashMap.newKeySet();

    @Override
    public AuthorizationResult authorize(AuthorizationRequest request) {
        long amount = request.amount().amountMinor();
        AuthorizationResult stored = authorizations.computeIfAbsent(request.idempotencyKey(),
                key -> amount == DECLINED_AMOUNT
                        ? new AuthorizationResult.Declined("card_declined")
                        : new AuthorizationResult.Approved("psp_auth_" + UUID.randomUUID()));
        if (amount == AUTH_TIMEOUT_AMOUNT && responseAlreadyLost.add(request.idempotencyKey())) {
            return new AuthorizationResult.Unknown("timeout");
        }
        return stored;
    }

    @Override
    public CaptureResult capture(CaptureRequest request) {
        long amount = request.amount().amountMinor();
        CaptureResult stored = captures.computeIfAbsent(request.idempotencyKey(),
                key -> amount == CAPTURE_REJECTED_AMOUNT
                        ? new CaptureResult.Rejected("capture_not_allowed")
                        : new CaptureResult.Captured());
        if (amount == CAPTURE_TIMEOUT_AMOUNT && responseAlreadyLost.add(request.idempotencyKey())) {
            return new CaptureResult.Unknown("timeout");
        }
        return stored;
    }

    @Override
    public CancelResult cancel(CancelRequest request) {
        long amount = request.amount().amountMinor();
        CancelResult stored = cancellations.computeIfAbsent(request.idempotencyKey(),
                key -> amount == VOID_REJECTED_AMOUNT
                        ? new CancelResult.Rejected("void_not_allowed")
                        : new CancelResult.Cancelled());

        if (amount == VOID_TIMEOUT_AMOUNT && responseAlreadyLost.add(request.idempotencyKey())) {
            return new CancelResult.Unknown("timeout");
        }
        return stored;
    }

    @Override
    public RefundResult refund(RefundRequest request) {
        long amount = request.amount().amountMinor();
        RefundResult stored = refunds.computeIfAbsent(request.idempotencyKey(),
                key -> amount == REFUND_REJECTED_AMOUNT
                        ? new RefundResult.Rejected("refund_not_allowed")
                        : new RefundResult.Refunded());

        if (amount == REFUND_TIMEOUT_AMOUNT && responseAlreadyLost.add(request.idempotencyKey())) {
            return new RefundResult.Unknown("timeout");
        }
        return stored;
    }
}
