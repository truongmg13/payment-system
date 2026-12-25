package com.acme.payments.domain.model;

/**
 * Lifecycle of a payment.
 *
 * <pre>
 * from                     action                  to
 * CREATED                  authorize               AUTHORIZED
 * CREATED                  fail                    FAILED
 * CREATED                  PSP outcome unknown     PENDING_CONFIRMATION
 * PENDING_CONFIRMATION     authorize               AUTHORIZED
 * PENDING_CONFIRMATION     fail                    FAILED
 * AUTHORIZED               capture                 CAPTURED
 * AUTHORIZED               void                    VOIDED
 * </pre>
 *
 * PENDING_CONFIRMATION means we asked the PSP to authorize but never learned the outcome
 * (timeout, connection reset). It is NOT a failure: the PSP may have approved the payment.
 * CAPTURED, FAILED and VOIDED are terminal states (refunds will be added in a later step)
 */
public enum PaymentStatus {
    CREATED,
    PENDING_CONFIRMATION,
    AUTHORIZED,
    CAPTURED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    FAILED,
    VOIDED;

    public boolean isTerminal() {
        return this == REFUNDED || this == FAILED || this == VOIDED;
    }

    /** True while the PSP's authorization decision is still to be recorded. */
    public boolean isWaitingAuthorization() {
        return this == CREATED || this == PENDING_CONFIRMATION;
    }

    /** True when money has been captured and part of it may still be returned */
    public boolean isRefundable() {
        return this == CAPTURED || this == PARTIALLY_REFUNDED;
    }
}
