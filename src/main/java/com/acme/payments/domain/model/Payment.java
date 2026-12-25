package com.acme.payments.domain.model;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.exception.RefundExceedsRefundableAmountException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.acme.payments.domain.model.PaymentEvent.*;

/**
 * Payment aggregate root. All state changes go through its methods, which enforce
 * the state machine and record domain events. No framework dependency.
 */
public class Payment {

    private final PaymentId id;
    private final String merchantId;
    private final Money amount;
    private final Instant createdAt;

    private PaymentStatus status;
    private String pspReference;
    private String failureReason;
    private Instant updatedAt;

    /** Optimistic-locking version; managed by the persistence adapter */
    private long version;

    private final List<Refund> refunds = new ArrayList<>();
    private final List<PaymentEvent> pendingEvents = new ArrayList<>();

    private Payment(PaymentId id, String merchantId, Money amount, PaymentStatus status,
                    String pspReference, String failureReason, List<Refund> refunds, Instant createdAt,
                    Instant updatedAt, long version) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.merchantId = requireNonBlank(merchantId, "merchantId must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.pspReference = pspReference;
        this.failureReason = failureReason;
        this.refunds.addAll(refunds);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        this.version = version;
    }

    /** Creates a new payment in status CREATED and records {@link PaymentCreated} */
    public static Payment create(PaymentId id, String merchantId, Money amount, Instant now) {
        Payment payment = new Payment(id, merchantId, amount, PaymentStatus.CREATED, null, null, List.of(), now, now, 0L);
        payment.pendingEvents.add(new PaymentCreated(id, merchantId, amount, now));
        return payment;
    }

    /** Rebuilds an aggregate from storage. Records no events */
    public static Payment reconstitute(PaymentId id, String merchantId, Money amount, PaymentStatus status,
                                      String pspReference, String failureReason, List<Refund> refunds, Instant createdAt,
                                      Instant updatedAt, long version) {
        return new Payment(id, merchantId, amount, status, pspReference, failureReason, refunds, createdAt, updatedAt, version);
    }

    // --- behavior --------------

    public void authorize(String pspReference, Instant now) {
        requireAwaitingAuthorization("authorize");
        this.pspReference = pspReference;
        transitionTo(PaymentStatus.AUTHORIZED, now);
        pendingEvents.add(new PaymentAuthorized(id, pspReference, now));
    }

    public void fail(String reason, Instant now) {
        requireAwaitingAuthorization("fail");
        this.failureReason = reason;
        transitionTo(PaymentStatus.FAILED, now);
        pendingEvents.add(new PaymentAuthorizationFailed(id, reason, now));
    }

    /** The PSP call ended without an answer: the payment may or may not have been authorized */
    public void markPendingConfirmation(Instant now) {
        requireStatus(PaymentStatus.CREATED, "mark as pending confirmation");
        transitionTo(PaymentStatus.PENDING_CONFIRMATION, now);
        pendingEvents.add(new PaymentOutcomeUncertain(id, now));
    }

    public void capture(Instant now) {
        requireStatus(PaymentStatus.AUTHORIZED, "capture");
        transitionTo(PaymentStatus.CAPTURED, now);
        pendingEvents.add(new PaymentCaptured(id, now));
    }

    public void voidAuthorization(Instant now) {
        requireStatus(PaymentStatus.AUTHORIZED, "void");
        transitionTo(PaymentStatus.VOIDED, now);
        pendingEvents.add(new PaymentVoided(id, now));
    }

    // --- refunds -----------------

    /**
     * Reserves money for a refund. The payment status does not change yet; the amount counts
     * against {@link #refundableMinor()} immediately, so concurrent requests cannot refund
     * more than was captured. The reservation is released by {@link #failRefund}
     */
    public Refund requestRefund(RefundId refundId, String idempotencyKey, long amountMinor, Instant now) {
        if (!status.isRefundable()) {
            throw new InvalidPaymentStateException(status, "refund");
        }
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Refund amount must be strictly positive, got " + amountMinor);
        }
        if (amountMinor > refundableMinor()) {
            throw new RefundExceedsRefundableAmountException(id, amountMinor, refundableMinor());
        }
        Refund refund = Refund.request(refundId, idempotencyKey, amountMinor, now);
        refunds.add(refund);
        this.updatedAt = now;
        pendingEvents.add(new RefundRequested(id, refundId, amountMinor, now));
        return refund;
    }

    /** The PSP returned the money: the reservation becomes a refund that happened */
    public void completeRefund(RefundId refundId, Instant now) {
        Refund refund = refund(refundId);
        refund.succeed(now);
        transitionTo(refundedMinor() == amount.amountMinor()
                ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED, now);
        pendingEvents.add(new PaymentRefunded(id, refundId, refund.amountMinor(), refundedMinor(), now));
    }

    /** The PSP refused the refund: the reserved money is available again */
    public void failRefund(RefundId refundId, String reason, Instant now) {
        refund(refundId).fail(reason, now);
        this.updatedAt = now;
        pendingEvents.add(new RefundFailed(id, refundId, reason, now));
    }

    public List<Refund> refunds() { return List.copyOf(refunds); }

    /** @throws IllegalArgumentException if this payment has no such refund */
    public Refund refund(RefundId refundId) {
        return refunds.stream().filter(r -> r.id().equals(refundId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Payment %s has no refund %s".formatted(id, refundId)));
    }

    public Optional<Refund> refundByKey(String idempotencyKey) {
        return refunds.stream().filter(r -> r.idempotencyKey().equals(idempotencyKey)).findFirst();
    }

    /** Money already returned to the customer */
    public long refundedMinor() {
        return refunds.stream().filter(r -> r.status() == RefundStatus.SUCCEEDED)
                .mapToLong(Refund::amountMinor).sum();
    }

    /** Money reserved by refunds whose PSP outcome is not recorded yet */
    public long pendingRefundMinor() {
        return refunds.stream().filter(r -> r.status() == RefundStatus.PENDING)
                .mapToLong(Refund::amountMinor).sum();
    }

    /** What can still be requested: amount - refunded - reserved */
    public long refundableMinor() {
        return amount.amountMinor() - refundedMinor() - pendingRefundMinor();
    }

    /** Returns and clears the events recorded since the last call (read by the application layer) */
    public List<PaymentEvent> pullEvents() {
        List<PaymentEvent> events = List.copyOf(pendingEvents);
        pendingEvents.clear();
        return events;
    }

    // --- getters ----------------

    public PaymentId id() { return id; }
    public String merchantId() { return merchantId; }
    public Money amount() {
        return amount;
    }
    public Instant createdAt() {
        return createdAt;
    }

    public PaymentStatus status() {
        return status;
    }

    public String pspReference() {
        return pspReference;
    }

    public String failureReason() {
        return failureReason;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }


    // --- internals -------
    private void requireStatus(PaymentStatus expected, String action) {
        if (status != expected)  {
            throw new InvalidPaymentStateException(status, action);
        }
    }

    private void requireAwaitingAuthorization(String action) {
        if (!status.isWaitingAuthorization()) {
            throw new InvalidPaymentStateException(status, action);
        }
    }

    private void transitionTo(PaymentStatus next, Instant now) {
        this.status = next;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    private static String requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

}
