package com.acme.payments.infrastructure.persistence;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import java.util.Currency;
import java.util.Optional;

/**
 * Adapter implementing the domain {@link com.acme.payments.domain.model.port.PaymentRepository} port with Spring Data JPA.
 * Concurrency is guarded twice: an explicit version comparison (stale aggregated loaded
 * earlier) and Hibernate's {@code @Version} check at flush time (race inside the transaction).
 */
@Repository
class JpaPaymentRepository implements PaymentRepository {

    private final SpringDataPaymentRepository jpa;

    JpaPaymentRepository(SpringDataPaymentRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<Payment> findById(PaymentId id) {
        return jpa.findById(id.value()).map(JpaPaymentRepository::toDomain);
    }

    @Override
    public void save(Payment payment) {
        try {
            PaymentJpaEntity entity = jpa.findById(payment.id().value())
                    .map(existing -> update(existing, payment))
                    .orElseGet(() -> toNewEntity(payment));

            jpa.saveAndFlush(entity);
        } catch (OptimisticLockingFailureException e) {
            throw new ConcurrentPaymentModificationException(payment.id());
        }
    }

    private static PaymentJpaEntity update(PaymentJpaEntity existing, Payment payment) {
        if (existing.getVersion() != payment.version()) {
            throw new ConcurrentPaymentModificationException(payment.id());
        }
        existing.applyMutableState(payment.status().name(), payment.pspReference(),
                payment.failureReason(), payment.updatedAt());
        return existing;
    }

    private static PaymentJpaEntity toNewEntity(Payment payment) {
        return new PaymentJpaEntity(
                payment.id().value(), payment.merchantId(),
                payment.amount().amountMinor(), payment.amount().currency().getCurrencyCode(),
                payment.status().name(), payment.pspReference(), payment.failureReason(),
                payment.createdAt(), payment.updatedAt());
    }

    private static Payment toDomain(PaymentJpaEntity e) {
        return Payment.reconstitute(
                new PaymentId(e.getId()),
                e.getMerchantId(),
                new Money(e.getAmountMinor(), Currency.getInstance(e.getCurrency())),
                PaymentStatus.valueOf(e.getStatus()),
                e.getPspReference(),
                e.getFailureReason(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                e.getVersion()
        );
    }
}
