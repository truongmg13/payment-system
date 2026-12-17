package com.acme.payments.application.service;

import com.acme.payments.application.port.PaymentGateway;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

import static com.acme.payments.application.port.PaymentGateway.AuthorizationRequest;
import static com.acme.payments.application.port.PaymentGateway.AuthorizationResult;

/**
 * Ask the PSP to authorize a payment and records the answer
 *
 * <p>
 *     The PSP is called OUTSIDE any database transaction (a slow PSP must not hold a connection
 *     or a lock), so the work is split in three steps:
 *     <ol>
 *         <li>read the payment (short transaction)</li>
 *         <li>call the PSP with a key derived from the payment id: repeating the call is safe</li>
 *         <li>record the result (short transaction, optimistic lock, re-checked against the current state)</li>
 *     </ol>
 *     The operation is idempotent: calling it again for an authorized payment returns it unchanged,
 *     and calling it again for a PENDING_CONFIRMATION payment simply asks the PSP again.
 * </p>
 */
@Service
public class AuthorizePaymentService {

    private final GetPaymentService getPayment;
    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AuthorizePaymentService(GetPaymentService getPayment, PaymentRepository payments, PaymentGateway gateway, TransactionTemplate tx, Clock clock) {
        this.getPayment = getPayment;
        this.payments = payments;
        this.gateway = gateway;
        this.tx = tx;
        this.clock = clock;
    }

    public Payment authorize(String merchantId, PaymentId id) {
        Payment payment = tx.execute(status -> getPayment.get(merchantId, id));

        if (payment.status() == PaymentStatus.AUTHORIZED) {
            return payment; // already done: repeating the request change nothing
        }
        if (!payment.status().isWaitingAuthorization()) {
            throw new InvalidPaymentStateException(payment.status(), "authorize");
        }

        AuthorizationResult result = gateway.authorize(
                new AuthorizationRequest(id, payment.amount(), "auth-" + id)
        );
        return ConcurrencyRetry.run(() -> tx.execute(status -> record(merchantId, id, result)));
    }

    private Payment record(String merchantId, PaymentId id, AuthorizationResult result) {
        Payment payment = getPayment.get(merchantId, id);
        if (!payment.status().isWaitingAuthorization()) {
            return payment; // a concurrent request already recorded the (identical) PSP answer
        }

        var now = clock.instant();
        switch (result) {
            case AuthorizationResult.Approved approved -> payment.authorize(approved.pspReference(), now);
            case AuthorizationResult.Declined declined -> payment.fail(declined.reason(), now);
            case AuthorizationResult.Unknown unknown -> {
                if (payment.status() == PaymentStatus.PENDING_CONFIRMATION) {
                    return payment;
                }
                payment.markPendingConfirmation(now);
            }
        }

        payments.save(payment);
        // Domain events stay on the aggregate for now; step 5 stores them in the outbox here;
        return payment;
    }


}
