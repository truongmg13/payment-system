package com.acme.payments.domain.model;

import com.acme.payments.domain.exception.InvalidRefundStateException;

import java.time.Instant;
import java.util.Objects;

/**
 * A refund of (part of) a payment. It lives inside the {@link Payment} aggregate, because
 * rule "refunds never exceed the captured amount" can only be enforced by whoever sees all
 * refunds of the payment at once. Only the aggregate changes its state.
 */
public class Refund {

    private final RefundId id;
    private final String idempotencyKey;
    private final long amountMinor;
    private final Instant createdAt;

    private RefundStatus status;
    private String failureReason;
    private Instant updatedAt;

    private Refund(RefundId id, String idempotencyKey, long amountMinor,
                  RefundStatus status, String failureReason, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        this.idempotencyKey = idempotencyKey;
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Refund amount must be strictly positive, got " + amountMinor);
        }
        this.amountMinor = amountMinor;
        this.status = Objects.requireNonNull(status, "status");
        this.failureReason = failureReason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(createdAt, "updatedAt");
    }

    static Refund request(RefundId id, String idempotencyKey, long amountMinor, Instant now) {
        return new Refund(id, idempotencyKey, amountMinor, RefundStatus.PENDING, null, now, now);
    }

    /** Rebuilds a refund from storage. */
    public static Refund reconstitute(RefundId id, String idempotencyKey, long amountMinor,
                                      RefundStatus status, String failureReason, Instant createdAt, Instant updatedAt) {
        return new Refund(id, idempotencyKey, amountMinor, status, failureReason, createdAt, updatedAt);
    }

    void succeed(Instant now) {
        requirePending("complete");
        this.status = RefundStatus.SUCCEEDED;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    void fail(String reason, Instant now) {
        requirePending("fail");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        this.status = RefundStatus.FAILED;
        this.failureReason = reason;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    private void requirePending(String action) {
        if (status != RefundStatus.PENDING) {
            throw new InvalidRefundStateException(id, status, action);
        }
    }

    public RefundId id() { return id;}
    public String idempotencyKey() { return idempotencyKey;}
    public long amountMinor() { return amountMinor;}
    public RefundStatus status() { return status;}
    public String failureReason() { return failureReason;}
    public Instant createdAt() { return createdAt;}
    public Instant updatedAt() { return updatedAt;}

}
