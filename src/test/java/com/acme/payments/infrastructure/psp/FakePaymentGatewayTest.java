package com.acme.payments.infrastructure.psp;

import com.acme.payments.application.port.PaymentGateway;
import com.acme.payments.application.port.PaymentGateway.AuthorizationRequest;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;
import org.junit.jupiter.api.Test;

import static com.acme.payments.application.port.PaymentGateway.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The safety of "retry after an unknown outcome" rests on the PSP deduplicating by
 * idempotency key. These tests pin that behavior in the fake.
 */
class FakePaymentGatewayTest {

    private final FakePaymentGateway gateway = new FakePaymentGateway();

    private AuthorizationRequest authRequest(long amount, String key) {
        return new AuthorizationRequest(PaymentId.newId(), Money.of(amount, "EUR"), key);
    }

    private CaptureRequest captureRequest(long amount, String key) {
        return new CaptureRequest(PaymentId.newId(), "psp-ref", Money.of(amount, "EUR"), key);
    }

    @Test
    void sameKeyReturnsTheSameApprovalInsteadOfAuthorizingTwice() {
        var request = authRequest(1000, "auth-1");

        var first = gateway.authorize(request);
        var second = gateway.authorize(request);

        assertThat(first).isInstanceOf(AuthorizationResult.Approved.class);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void differentKeysAreDifferentAuthorizations() {
        var a = gateway.authorize(authRequest(1000, "auth-a"));
        var b = gateway.authorize(authRequest(1000, "auth-b"));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void declinedAmountIsDeclinedEveryTime() {
        var request = authRequest(FakePaymentGateway.DECLINED_AMOUNT, "auth-d");

        assertThat(gateway.authorize(request)).isEqualTo(new AuthorizationResult.Declined("card_declined"));
        assertThat(gateway.authorize(request)).isEqualTo(new AuthorizationResult.Declined("card_declined"));
    }

    @Test
    void lostAuthorizationResponseIsUnknownOnceThenTheOriginalApproval() {
        var request = authRequest(FakePaymentGateway.AUTH_TIMEOUT_AMOUNT, "auth-t");

        var first = gateway.authorize(request);
        var second = gateway.authorize(request);
        var third = gateway.authorize(request);

        assertThat(first).isInstanceOf(AuthorizationResult.Unknown.class);
        assertThat(second).isInstanceOf(AuthorizationResult.Approved.class);
        assertThat(third).isEqualTo(second);
    }

    @Test
    void lostCaptureResponseIsUnknownOnceThenCaptured() {
        var request = captureRequest(FakePaymentGateway.CAPTURE_TIMEOUT_AMOUNT, "cap-t");

        assertThat(gateway.capture(request)).isInstanceOf(CaptureResult.Unknown.class);
        assertThat(gateway.capture(request)).isInstanceOf(CaptureResult.Captured.class);
        assertThat(gateway.capture(request)).isInstanceOf(CaptureResult.Captured.class);
    }

    @Test
    void rejectedCaptureStaysRejected() {
        var request = captureRequest(FakePaymentGateway.CAPTURE_REJECTED_AMOUNT, "cap-r");

        assertThat(gateway.capture(request)).isInstanceOf(CaptureResult.Rejected.class);
        assertThat(gateway.capture(request)).isInstanceOf(CaptureResult.Rejected.class);
    }
}