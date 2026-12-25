package com.acme.payments.domain.model;

/**
 * PENDING: money is reserved and the PSP has been (or is about to be) asked.
 * SUCCEEDED: the PSP returned the money.
 * FAILED: the PSP refused; the reservation is released.
 */
public enum RefundStatus {
    PENDING,
    SUCCEEDED,
    FAILED
}
