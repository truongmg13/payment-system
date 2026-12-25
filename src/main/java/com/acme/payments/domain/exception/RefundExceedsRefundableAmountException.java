package com.acme.payments.domain.exception;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.RefundId;
import com.acme.payments.domain.model.RefundStatus;

/** More money was requested than is left to refund (captured minus refunded minus reserved) */
public class RefundExceedsRefundableAmountException extends DomainException {
    public RefundExceedsRefundableAmountException(PaymentId id, long requestedMinor, long refundableMinor) {
        super("Cannot refund %s on payment %s: only %d can still be refunded".
                formatted(requestedMinor, id, refundableMinor));
    }
}
