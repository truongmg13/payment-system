package com.acme.payments.infrastructure.persistence;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;
import com.acme.payments.domain.model.*;
import com.acme.payments.domain.model.port.PaymentRepository;
import com.acme.payments.infrastructure.outbox.OutboxWriter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Adapter implementing the domain {@link com.acme.payments.domain.model.port.PaymentRepository} port with Spring Data JPA.
 * Saving also writes the aggregate's pending domain events to the outbox, in the same
 * transaction, so a stage change and its events never get out of step.
 * Concurrency is guarded twice: an explicit version comparison (stale aggregated loaded
 * earlier) and Hibernate's {@code @Version} check at flush time (race inside the transaction).
 */
@Repository
class JpaPaymentRepository implements PaymentRepository {

    private final SpringDataPaymentRepository jpa;
    private final OutboxWriter outbox;

    JpaPaymentRepository(SpringDataPaymentRepository jpa, OutboxWriter outbox) {
        this.jpa = jpa;
        this.outbox = outbox;
    }

    @Override
    public Optional<Payment> findById(PaymentId id) {
        return jpa.findById(id.value()).map(JpaPaymentRepository::toDomain);
    }

    @Override
    public Optional<Payment> findByRefundKey(String merchantId, String idempotencyKey) {
        return jpa.findByRefundKey(merchantId, idempotencyKey).map(JpaPaymentRepository::toDomain);
    }

    @Override
    public void save(Payment payment) {
        try {
            Optional<PaymentJpaEntity> existing = jpa.findById(payment.id().value());
            if (existing.isPresent()) {
                update(existing.get(), payment);
                jpa.flush();
            } else {
                jpa.saveAndFlush(toNewEntity(payment));
            }
            // After the aggregate row is written (and locked): events of one payment get their
            // outbox sequence numbers in the same order as its state changes
            outbox.append(payment.pullEvents());
        } catch (OptimisticLockingFailureException e) {
            throw new ConcurrentPaymentModificationException(payment.id());
        } catch (DataIntegrityViolationException e) {
            // The only constraint two honest requests can collide on is the unique refund
            // (merchant, Idempotency-Key): the loser is told to retry, and on retry it finds the
            // winner's refund. Any other violation is a bug and keeps its cause for diagnosis.
            throw new ConcurrentPaymentModificationException(payment.id(), e);
        }
    }

    private static void update(PaymentJpaEntity existing, Payment payment) {
        if (existing.getVersion() != payment.version()) {
            throw new ConcurrentPaymentModificationException(payment.id());
        }
        existing.applyMutableState(payment.status().name(), payment.pspReference(), payment.failureReason(),
                payment.refundedMinor(), payment.pendingRefundMinor(), payment.updatedAt());

        Map<UUID, RefundJpaEntity> stored = existing.getRefunds().stream()
                .collect(Collectors.toMap(RefundJpaEntity::getId, Function.identity()));
        for (Refund refund : payment.refunds()) {
            RefundJpaEntity entity = stored.get(refund.id().value());
            if (entity == null) {
                existing.addRefund(toNewRefundEntity(payment, refund));
            } else {
                entity.applyState(refund.status().name(), refund.failureReason(), refund.updatedAt());
            }
        }
    }

    private static PaymentJpaEntity toNewEntity(Payment payment) {
        PaymentJpaEntity entity = new PaymentJpaEntity(
                payment.id().value(), payment.merchantId(),
                payment.amount().amountMinor(), payment.amount().currency().getCurrencyCode(),
                payment.status().name(), payment.pspReference(), payment.failureReason(),
                payment.createdAt(), payment.updatedAt());
        payment.refunds().forEach(refund -> entity.addRefund(toNewRefundEntity(payment, refund)));
        return entity;
    }

    private static RefundJpaEntity toNewRefundEntity(Payment payment, Refund refund) {
        return new RefundJpaEntity(refund.id().value(), payment.merchantId(), refund.idempotencyKey(), refund.amountMinor(),
                refund.status().name(), refund.failureReason(), refund.createdAt(), refund.updatedAt());
    }

    private static Payment toDomain(PaymentJpaEntity e) {
        return Payment.reconstitute(
                new PaymentId(e.getId()),
                e.getMerchantId(),
                new Money(e.getAmountMinor(), Currency.getInstance(e.getCurrency())),
                PaymentStatus.valueOf(e.getStatus()),
                e.getPspReference(),
                e.getFailureReason(),
                e.getRefunds().stream().map(JpaPaymentRepository::toDomain).toList(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                e.getVersion()
        );
    }

    private static Refund toDomain(RefundJpaEntity e) {
        return Refund.reconstitute(
                new RefundId(e.getId()),
                e.getIdempotencyKey(),
                e.getAmountMinor(),
                RefundStatus.valueOf(e.getStatus()),
                e.getFailureReason(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }
}
