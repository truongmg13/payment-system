package com.acme.payments.application.service;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.command.CreatePaymentResult;
import com.acme.payments.application.exception.IdempotencyKeyReusedException;
import com.acme.payments.application.exception.IdempotencyRecordAlreadyExistsException;
import com.acme.payments.application.port.IdempotencyRecord;
import com.acme.payments.application.port.IdempotencyStore;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;

/**
 * Creates a payment exactly once per (merchant, idempotency-key).
 *
 * <p>The payment and its idempotency record are written in ONE transaction, so they are
 * consistent: either both exist or neither does. Two concurrent requests with the same key
 * race on the database unique constraint; the loser rolls back (its payment too) and then
 * replays the winner's result in a fresh transaction</p>
 */
@Service
public class CreatePaymentService {

    private final PaymentRepository payments;
    private final IdempotencyStore idempotencyStore;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CreatePaymentService(PaymentRepository payments, IdempotencyStore idempotencyStore, TransactionTemplate tx, Clock clock) {
        this.payments = payments;
        this.idempotencyStore = idempotencyStore;
        this.tx = tx;
        this.clock = clock;
    }

    public CreatePaymentResult create(CreatePaymentCommand command) {
        requireNonBlank(command.merchantId(), "merchantId");
        requireNonBlank(command.idempotencyKey(), "idempotencyKey");
        try {
            return tx.execute(status -> createOrReplay(command));
        } catch (IdempotencyRecordAlreadyExistsException lostRace) {
            return tx.execute(status -> replay(command))
                    .orElseThrow(() -> lostRace);
        }
    }

    private CreatePaymentResult createOrReplay(CreatePaymentCommand command) {
        Optional<CreatePaymentResult> existing = replay(command);
        if (existing.isPresent()) {
            return existing.get();
        }

        var now = clock.instant();
        Payment payment = Payment.create(PaymentId.newId(), command.merchantId(), Money.of(command.amountMinor(), command.currency().trim().toUpperCase()), now);
        payments.save(payment);
        idempotencyStore.save(new IdempotencyRecord(command.merchantId(), command.idempotencyKey(), command.requestFingerprint(), payment.id(), now));
        // Domain events stay on the aggregate for now;
        return new CreatePaymentResult(payment, false);
    }

    private Optional<CreatePaymentResult> replay(CreatePaymentCommand command) {
        return idempotencyStore.find(command.merchantId(), command.idempotencyKey())
                .map(record -> {
                    if (!record.requestHash().equals(command.requestFingerprint())) {
                        throw new IdempotencyKeyReusedException(command.idempotencyKey());
                    }
                    Payment payment = payments.findById(record.paymentId()).orElseThrow(
                            () -> new IllegalStateException("Idempotency record points to a missing payment " + record.paymentId())
                    );
                    return new CreatePaymentResult(payment, true);
                });
    }

    private static String requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }


}
