package com.acme.payments.domain.model;

/**
 * Lifecycle of a payment.
 *
 * <pre>
 *     CREATED -- authorize --> AUTHORIZED -- capture --> CAPTURED
 *        '                         '
 *        ' -- fail --> FAILED      ' -- void --> VOIDED
 * </pre>
 *
 * CAPTURED, FAILED and VOIDED are terminal states (refunds will be added in a later step)
 */
public enum PaymentStatus {
    CREATED,
    AUTHORIZED,
    CAPTURED,
    FAILED,
    VOIDED;

    public boolean isTerminal() {
        return this == CAPTURED || this == FAILED || this == VOIDED;
    }

}
