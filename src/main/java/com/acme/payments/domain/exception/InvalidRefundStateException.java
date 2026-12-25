package com.acme.payments.domain.exception;

import com.acme.payments.domain.model.RefundId;
import com.acme.payments.domain.model.RefundStatus;

/** The refund is not in a status that allows the operation (it was already settled) */
public class InvalidRefundStateException extends DomainException {
    public InvalidRefundStateException(RefundId id, RefundStatus current, String attemptedAction) {
        super("Cannot %s refund %s in status %s".formatted(attemptedAction, id, current));
    }
}
