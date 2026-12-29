package com.acme.payments.application.service;

import com.acme.payments.application.exception.PspRejectedException;
import com.acme.payments.application.exception.PspUnavailableException;
import com.acme.payments.application.port.PaymentGateway;
import com.acme.payments.application.port.PaymentGateway.CancelResult;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

@Service
public class VoidPaymentService {

    private final GetPaymentService getPayment;
    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate tx;
    private final Clock clock;

    public VoidPaymentService(GetPaymentService getPayment, PaymentRepository payments, PaymentGateway gateway, TransactionTemplate tx, Clock clock) {
        this.getPayment = getPayment;
        this.payments = payments;
        this.gateway = gateway;
        this.tx = tx;
        this.clock = clock;
    }

    public Payment voidPayment(String merchantId, PaymentId id) {
        Payment payment = tx.execute(status -> getPayment.get(merchantId, id));

        if (payment.status() == PaymentStatus.VOIDED) {
            return payment; // already done: repeating the request changes nothing
        }

        if (payment.status() != PaymentStatus.AUTHORIZED) {
            throw new InvalidPaymentStateException(payment.status(), "void");
        }

        CancelResult result = gateway.cancel(new PaymentGateway.CancelRequest(
                id, payment.pspReference(), payment.amount(), "void-" + id
        ));

        return switch (result) {
            case CancelResult.Cancelled cancelled ->
                    ConcurrencyRetry.run(() -> tx.execute(status -> recordVoid(merchantId, id)));
            case CancelResult.Rejected rejected -> throw new PspRejectedException("void", id, rejected.reason());
            case CancelResult.Unknown unknown -> throw new PspUnavailableException("void", id);
        };
    }

    private Payment recordVoid(String merchantId, PaymentId id) {
        Payment payment = getPayment.get(merchantId, id);
        if (payment.status() == PaymentStatus.VOIDED) {
            return payment; // a concurrent request already recorded it
        }
        payment.voidAuthorization(clock.instant());
        payments.save(payment);
        return payment;
    }

}
