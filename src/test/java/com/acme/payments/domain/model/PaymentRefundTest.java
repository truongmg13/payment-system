package com.acme.payments.domain.model;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.exception.InvalidRefundStateException;
import com.acme.payments.domain.exception.RefundExceedsRefundableAmountException;
import com.acme.payments.domain.model.PaymentEvent.RefundRequested;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static com.acme.payments.domain.model.PaymentEvent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentRefundTest {

    public static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    public static final Instant T1 = T0.plusSeconds(10);

    /** A captured payment of 1000 EUR */
    private Payment capturedPayment() {
        Payment p = Payment.create(PaymentId.newId(), "merchant-1", Money.of(1000, "EUR"), T0);
        p.authorize("psp-1", T0.plusSeconds(1));
        p.capture(T0.plusSeconds(2));
        p.pullEvents();
        return p;
    }

    private Refund request(Payment p, String key, long amount) {
        return p.requestRefund(RefundId.newId(), key, amount, T1);
    }

    // ----- requesting ---------------------

    @Test
    void requestingARefundReservesTheMoneyButKeepsTheStatus() {
        Payment p = capturedPayment();
        Refund refund = request(p, "k1", 300);

        assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(p.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(p.pendingRefundMinor()).isEqualTo(300);
        assertThat(p.refundedMinor()).isEqualTo(0);
        assertThat(p.refundableMinor()).isEqualTo(700);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(RefundRequested.class);
    }

    @Test
    void aRefundCannotExceedWhatIsLeft_countingReservedMoneyToo() {
        Payment p = capturedPayment();
        request(p, "k1", 600);

        assertThatThrownBy(() -> request(p, "k2", 401))
                .isInstanceOf(RefundExceedsRefundableAmountException.class);
        assertThat(p.refunds()).hasSize(1);

        request(p, "k3", 400); // exact what is left is fine
        assertThat(p.refundableMinor()).isZero();
    }

    @Test
    void aRefundMustBePositive() {
        Payment p = capturedPayment();
        assertThatThrownBy(() -> request(p, "k1", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> request(p, "k1", -5)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyCapturedPaymentsCanBeRefunded() {
        Payment created = Payment.create(PaymentId.newId(), "m", Money.of(1000, "EUR"), T0);
        Payment authorized = Payment.create(PaymentId.newId(), "m", Money.of(1000, "EUR"), T0);
        authorized.authorize("psp", T0);
        Payment voided = Payment.create(PaymentId.newId(), "m", Money.of(1000, "EUR"), T0);
        voided.authorize("psp", T0);
        voided.voidAuthorization(T0);
        Payment failed = Payment.create(PaymentId.newId(), "m", Money.of(1000, "EUR"), T0);
        failed.fail("declined", T0);

        for (Payment p: new Payment[] {created, authorized, voided, failed}) {
            assertThatThrownBy(() -> request(p, "k", 100)).isInstanceOf(InvalidPaymentStateException.class);
        }
    }

    // ----- settling ---------------------

    @Test
    void aPartialRefundMovesToPartiallyRefunded() {
        Payment p = capturedPayment();
        Refund refund = request(p, "k1", 300);
        p.pullEvents();

        p.completeRefund(refund.id(), T1.plusSeconds(1));

        assertThat(refund.status()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(p.status()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(p.refundedMinor()).isEqualTo(300);
        assertThat(p.pendingRefundMinor()).isZero();
        assertThat(p.pullEvents()).singleElement().isInstanceOfSatisfying(PaymentRefunded.class, e -> {
            assertThat(e.amountMinor()).isEqualTo(300);
            assertThat(e.totalRefundedMinor()).isEqualTo(300);
        });
    }

    @Test
    void refundEverythingMovesToRefundedInSeveralSteps() {
        Payment p = capturedPayment();
        Refund first = request(p, "k1", 300);
        p.completeRefund(first.id(), T1);
        assertThat(p.status()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);

        Refund rest = request(p, "k2", 700); // a partially refunded payment can be refunded again
        p.completeRefund(rest.id(), T1.plusSeconds(1));

        assertThat(p.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(p.refundedMinor()).isEqualTo(1000);
        assertThat(p.status().isTerminal()).isTrue();
        assertThatThrownBy(() -> request(p, "k3", 1)).isInstanceOf(InvalidPaymentStateException.class);
    }

    @Test
    void aFailedRefundReleaseTheReservation() {
        Payment p = capturedPayment();
        Refund refund = request(p, "k1", 1000);
        assertThat(p.refundableMinor()).isZero();
        p.pullEvents();

        p.failRefund(refund.id(), "refund_not_allowed", T1.plusSeconds(1));

        assertThat(refund.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(refund.failureReason()).isEqualTo("refund_not_allowed");
        assertThat(p.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(p.refundableMinor()).isEqualTo(1000);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(RefundFailed.class);
        request(p, "k2", 1000); // the whole amount can be requested again
    }

    @Test
    void aRefundCanOnlyBeSettledOnce() {
        Payment p = capturedPayment();
        Refund done = request(p, "k1", 100);
        p.completeRefund(done.id(), T1);
        Refund failed = request(p, "k2", 100);
        p.failRefund(failed.id(), "no", T1);

        assertThatThrownBy(() -> p.completeRefund(done.id(), T1)).isInstanceOf(InvalidRefundStateException.class);
        assertThatThrownBy(() -> p.failRefund(done.id(), "no", T1)).isInstanceOf(InvalidRefundStateException.class);
        assertThatThrownBy(() -> p.completeRefund(failed.id(), T1)).isInstanceOf(InvalidRefundStateException.class);
        assertThat(p.refundedMinor()).isEqualTo(100);
    }

    @Test
    void anUnknownRefundIsRejected() {
        Payment p = capturedPayment();

        assertThatThrownBy(() -> p.completeRefund(RefundId.newId(), T1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refundsCanBeFoundByTheirIdempotencyKey() {
        Payment p = capturedPayment();
        Refund refund = request(p, "k1", 100);

        assertThat(p.refundByKey("k1")).contains(refund);
        assertThat(p.refundByKey("other")).isEmpty();
    }

}
