package com.acme.payments.application.service;

import com.acme.payments.application.exception.PaymentCaptureRejectedException;
import com.acme.payments.application.exception.PspUnavailableException;
import com.acme.payments.application.port.PaymentGateway;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

import static com.acme.payments.application.port.PaymentGateway.CaptureRequest;
import static com.acme.payments.application.port.PaymentGateway.CaptureResult;

/**
 * Captures an authorized payment. Same three-step shape as {@link AuthorizePaymentService}:
 * the PSP is called outside a transaction with a key derived from the payment id.
 *
 * <p>
 *     If the PSP does not answer, the payment stays AUTHORIZED and the caller gets
 *     {@link  com.acme.payments.application.exception.PspUnavailableException}:
 *     retrying is safe because the PSP deduplicates by the key.
 * </p>
 */
@Service
public class CapturePaymentService {

    private final GetPaymentService getPayment;
    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CapturePaymentService(GetPaymentService getPayment, PaymentRepository payments, PaymentGateway gateway, TransactionTemplate tx, Clock clock) {
        this.getPayment = getPayment;
        this.payments = payments;
        this.gateway = gateway;
        this.tx = tx;
        this.clock = clock;
    }

    public Payment capture(String merchantId, PaymentId id) {
        Payment payment = tx.execute(status -> getPayment.get(merchantId, id));

        if (payment.status() == PaymentStatus.CAPTURED) {
            return payment;
        }
        if (payment.status() != PaymentStatus.AUTHORIZED) {
            throw new InvalidPaymentStateException(payment.status(), "capture");
        }

        CaptureResult result = gateway.capture(new CaptureRequest(
                id, payment.pspReference(), payment.amount(), "capture-" + id
        ));

        return switch (result) {
            case CaptureResult.Captured captured ->
                    ConcurrencyRetry.run(() -> tx.execute(status -> recordCapture(merchantId, id)));
            case CaptureResult.Rejected rejected -> throw new PaymentCaptureRejectedException(id, rejected.reason());
            case CaptureResult.Unknown unknown -> throw new PspUnavailableException("capture", id);
        };
    }

    private Payment recordCapture(String merchantId, PaymentId id) {
        Payment payment = getPayment.get(merchantId, id);
        if (payment.status() == PaymentStatus.CAPTURED) {
            return payment;
        }
        payment.capture(clock.instant());
        payments.save(payment);
        // Domain events stay on the aggregate for now; step 5 stores them in the outbox here.
        return payment;
    }
}
