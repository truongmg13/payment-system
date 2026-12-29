package com.acme.payments.application.service;

import com.acme.payments.application.command.RefundPaymentCommand;
import com.acme.payments.application.command.RefundPaymentResult;
import com.acme.payments.application.exception.IdempotencyKeyReusedException;
import com.acme.payments.application.port.PaymentGateway;
import com.acme.payments.domain.model.*;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;

import static com.acme.payments.application.port.PaymentGateway.*;

/**
 * Refunds (part of) a captured payment, exactly once per (merchant, Idempotency-Key)
 *
 * <p>Three steps, with the PSP called outside any transaction</p>
 * <ol>
 *     <li><b>Reserve</b> (transaction): look the key up; if it was used, replay that refund.
 *          Otherwise, add a PENDING refund to the payment. Its amount counts against what can still
 *          be refunded straight away, so concurrent requests cannot refund more than was captured;
 *          The optimistic lock serializes them, and a loser re-reads and re-checks. </li>
 *     <li><b>Ask the PSP</b>, with a key derived from the refund id (repeating it is safe).</li>
 *     <li><b>Settle</b> (transaction): SUCCEEDED, or FAILED, which releases the reservation.
 *          If the PSP did not answer, the refund stays PENDING and the money stays reserved;
 *          sending the same request again asks the PSP again and settles it.</li>
 * </ol>
 */
@Service
public class RefundPaymentService {

    private final GetPaymentService getPayment;
    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate tx;
    private final Clock clock;

    public RefundPaymentService(GetPaymentService getPayment, PaymentRepository payments, PaymentGateway gateway, TransactionTemplate tx, Clock clock) {
        this.getPayment = getPayment;
        this.payments = payments;
        this.gateway = gateway;
        this.tx = tx;
        this.clock = clock;
    }

    public RefundPaymentResult refund(RefundPaymentCommand command) {
        if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }

        // 1. reserve (or replay)
        Reservation reservation = ConcurrencyRetry.run(() -> tx.execute(status -> reserve(command)));
        Refund refund = reservation.refund();
        if (refund.status() != RefundStatus.PENDING) {
            return new RefundPaymentResult(reservation.payment(), refund, reservation.replayed());
        }

        // 2. ask the PSP (no transaction open)
        Payment payment = reservation.payment();
        RefundResult result = gateway.refund(new RefundRequest(
                payment.id(), refund.id(), payment.pspReference(),
                Money.of(refund.amountMinor(), payment.amount().currency().getCurrencyCode()),
                "refund-" + refund.id()
        ));

        // 3. settle
        Payment settled = switch (result) {
            case RefundResult.Refunded refunded ->
                ConcurrencyRetry.run(() -> tx.execute(status -> settle(command, refund.id(), null)));
            case RefundResult.Rejected rejected ->
                ConcurrencyRetry.run(() -> tx.execute(status -> settle(command, refund.id(), rejected.reason())));
            case RefundResult.Unknown unknown -> payment; // stays PENDING, money stays reserved
        };
        return new RefundPaymentResult(settled, settled.refund(refund.id()), reservation.replayed());
    }

    private record Reservation(Payment payment, Refund refund, boolean replayed) {}

    private Reservation reserve(RefundPaymentCommand command) {
        Optional<Payment> existing = payments.findByRefundKey(command.merchantId(), command.idempotencyKey());
        if (existing.isPresent()) {
            Payment payment = existing.get();
            Refund refund = payment.refundByKey(command.idempotencyKey()).orElseThrow();
            if (!payment.id().equals(command.paymentId()) || refund.amountMinor() != command.amountMinor()) {
                throw new IdempotencyKeyReusedException(command.idempotencyKey());
            }
            return new Reservation(payment, refund, true);
        }

        Payment payment = getPayment.get(command.merchantId(), command.paymentId());
        Refund refund = payment.requestRefund(RefundId.newId(), command.idempotencyKey(),
                command.amountMinor(), clock.instant());
        payments.save(payment);
        return new Reservation(payment, refund, false);
    }

    /** @param failureReason null when the PSP returned the money, otherwise why it refused */
    private Payment settle(RefundPaymentCommand command, RefundId refundId, String failureReason) {
        Payment payment = getPayment.get(command.merchantId(), command.paymentId()); // fresh state and version
        if (payment.refund(refundId).status() != RefundStatus.PENDING) {
            return payment; // a concurrent request already settle it
        }
        if (failureReason == null) {
            payment.completeRefund(refundId, clock.instant());
        } else {
            payment.failRefund(refundId, failureReason, clock.instant());
        }
        payments.save(payment);
        return payment;
    }
}
