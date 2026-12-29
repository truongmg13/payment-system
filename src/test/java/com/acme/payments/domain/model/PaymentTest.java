package com.acme.payments.domain.model;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.model.PaymentEvent.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    public static final Instant T0 = Instant.parse("2024-01-01T00:00:00Z");
    public static final Instant T1 = T0.plusSeconds(5);

    private Payment newPayment() {
        return Payment.create(PaymentId.newId(), "merchant-1", Money.of(1000, "EUR"), T0);
    }

    private Payment authorizedPayment() {
        Payment p = newPayment();
        p.authorize("psp-ref-1", T1);
        p.pullEvents();
        return p;
    }

    @Test
    void newPaymentIsCreatedAndRecordsEvent() {
        Payment p = newPayment();

        assertThat(p.status()).isEqualTo(PaymentStatus.CREATED);
        assertThat(p.createdAt()).isEqualTo(T0);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentCreated.class);
    }

    @Test
    void pullEventsClearsPendingEvents() {
        Payment p = newPayment();
        p.pullEvents();
        assertThat(p.pullEvents()).isEmpty();
    }

    @Test
    void authorizeMovesToAuthorizedAndStoresPspReference() {
        Payment p = newPayment();
        p.pullEvents();

        p.authorize("psp-ref-1", T1);

        assertThat(p.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(p.pspReference()).isEqualTo("psp-ref-1");
        assertThat(p.updatedAt()).isEqualTo(T1);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentAuthorized.class);
    }

    @Test
    void failMovesToFailedWithReason() {
        Payment p = newPayment();
        p.pullEvents();

        p.fail("card_declined", T1);

        assertThat(p.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.failureReason()).isEqualTo("card_declined");
        assertThat(p.updatedAt()).isEqualTo(T1);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentAuthorizationFailed.class);
    }

    @Test
    void captureMovesAuthorizedToCaptured() {
        Payment p = authorizedPayment();

        p.capture(T1.plusSeconds(1));

        assertThat(p.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentCaptured.class);
    }

    @Test
    void voidMovesAuthorizedToVoided() {
        Payment p = authorizedPayment();

        p.voidAuthorization(T1.plusSeconds(1));

        assertThat(p.status()).isEqualTo(PaymentStatus.VOIDED);
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentVoided.class);
    }

    @Test
    void cannotCaptureOrVoidBeforeAuthorization() {
        Payment p = newPayment();

        assertThatThrownBy(() -> p.capture(T1)).isInstanceOf(InvalidPaymentStateException.class);
        assertThatThrownBy(() -> p.voidAuthorization(T1)).isInstanceOf(InvalidPaymentStateException.class);
    }

    @Test
    void cannotAuthorizeTwice() {
        Payment p = authorizedPayment();

        assertThatThrownBy(() -> p.authorize("psp-ref-2", T1)).isInstanceOf(InvalidPaymentStateException.class);
        assertThat(p.pspReference()).isEqualTo("psp-ref-1");
    }

    @Test
    void unknownPspOutcomeMovesToPendingConfirmation() {
        Payment p = newPayment();
        p.pullEvents();

        p.markPendingConfirmation(T1);

        assertThat(p.status()).isEqualTo(PaymentStatus.PENDING_CONFIRMATION);
        assertThat(p.status().isTerminal()).isFalse();
        assertThat(p.pullEvents()).singleElement().isInstanceOf(PaymentOutcomeUncertain.class);
    }

    @Test
    void pendingConfirmationCanStillBeAuthorizedOrFailed() {
        Payment toAuthorize = newPayment();
        toAuthorize.markPendingConfirmation(T1);
        toAuthorize.authorize("psp-7", T1.plusSeconds(1));
        assertThat(toAuthorize.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(toAuthorize.pspReference()).isEqualTo("psp-7");

        Payment toFail = newPayment();
        toFail.markPendingConfirmation(T1);
        toFail.fail("declined", T1.plusSeconds(1));
        assertThat(toFail.status()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void pendingConfirmationCannotBeCapturedVoidedOrMarkedPendingAgain() {
        Payment p = newPayment();
        p.markPendingConfirmation(T1);

        assertThatThrownBy(() -> p.capture(T1.plusSeconds(1))).isInstanceOf(InvalidPaymentStateException.class);
        assertThatThrownBy(() -> p.voidAuthorization(T1.plusSeconds(1))).isInstanceOf(InvalidPaymentStateException.class);
        assertThatThrownBy(() -> p.markPendingConfirmation(T1.plusSeconds(1))).isInstanceOf(InvalidPaymentStateException.class);
    }

    @Test
    void cannotMarkAnAuthorizedPaymentAsPending() {
        Payment p = authorizedPayment();

        assertThatThrownBy(() -> p.markPendingConfirmation(T1.plusSeconds(1)))
                .isInstanceOf(InvalidPaymentStateException.class);
    }

    @Test
    void finishedStatesRejectAllAuthorizationTransitions() {
        Payment captured = authorizedPayment();
        captured.capture(T1);
        Payment failed = newPayment();
        failed.fail("declined", T1);
        Payment voided = authorizedPayment();
        voided.voidAuthorization(T1);

        for (Payment p: List.of(captured, failed, voided)) {
            assertThatThrownBy(() -> p.authorize("psp-ref-2", T1)).isInstanceOf(InvalidPaymentStateException.class);
            assertThatThrownBy(() -> p.fail("declined", T1)).isInstanceOf(InvalidPaymentStateException.class);
            assertThatThrownBy(() -> p.capture(T1)).isInstanceOf(InvalidPaymentStateException.class);
            assertThatThrownBy(() -> p.voidAuthorization(T1)).isInstanceOf(InvalidPaymentStateException.class);
        }
    }

    @Test
    void failedTransitionDoesNotRecordEventsOrChangeState() {
        Payment p = newPayment();
        p.pullEvents();

        assertThatThrownBy(() -> p.capture(T1)).isInstanceOf(InvalidPaymentStateException.class);

        assertThat(p.status()).isEqualTo(PaymentStatus.CREATED);
        assertThat(p.updatedAt()).isEqualTo(T0);
        List<PaymentEvent> events = p.pullEvents();
        assertThat(events).isEmpty();
    }

    @Test
    void reconstituteRestoresStateWithoutEvents() {
        PaymentId id = PaymentId.newId();

        Payment p = Payment.reconstitute(id, "merchant-1",
                Money.of(1000, "EUR"),
                PaymentStatus.AUTHORIZED, "psp-ref-1", null, List.of(),
                T0, T1, 3L);

        assertThat(p.id()).isEqualTo(id);
        assertThat(p.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(p.version()).isEqualTo(3L);
        assertThat(p.pullEvents()).isEmpty();
    }

    @Test
    void onlyFailedVoidedAndFullyRefundedAreTerminal() {
        assertThat(
                    Arrays.stream(PaymentStatus.values()).filter(PaymentStatus::isTerminal)
            ).containsExactlyInAnyOrder(PaymentStatus.FAILED, PaymentStatus.VOIDED, PaymentStatus.REFUNDED);
        assertThat(PaymentStatus.CAPTURED.isRefundable()).isTrue();
        assertThat(PaymentStatus.PARTIALLY_REFUNDED.isRefundable()).isTrue();
    }

}