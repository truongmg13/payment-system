package com.acme.payments.infrastructure.persistence;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.port.PaymentRepository;
import com.acme.payments.infrastructure.outbox.OutboxWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Run against the Flyway-migrated H2 (PostgreSQL mode) database from application.yml */
@DataJpaTest
@AutoConfigureTestDatabase
@Import({JpaPaymentRepository.class, OutboxWriter.class})
class JpaPaymentRepositoryTest {

    public static final Instant T0 = Instant.parse("2023-01-01T00:00:00Z").truncatedTo(ChronoUnit.MILLIS);
    public static final Instant T1 = T0.plusSeconds(5);

    @Autowired
    PaymentRepository repository;

    @Autowired
    JdbcTemplate jdbc;

    private Payment newPayment() {
        return Payment.create(PaymentId.newId(), "merchant-1", Money.of(1000, "USD"), T0);
    }

    @Test
    void savesAndLoadsANewPayment() {
        Payment payment = newPayment();
        repository.save(payment);

        Payment loaded = repository.findById(payment.id()).orElseThrow();

        assertThat(loaded.id()).isEqualTo(payment.id());
        assertThat(loaded.merchantId()).isEqualTo("merchant-1");
        assertThat(loaded.amount()).isEqualTo(Money.of(1000, "USD"));
        assertThat(loaded.status()).isEqualTo(PaymentStatus.CREATED);
        assertThat(loaded.createdAt()).isEqualTo(T0);
        assertThat(loaded.version()).isZero();
        assertThat(loaded.pullEvents()).isEmpty();
    }

    @Test
    void returnEmptyForUnknownId() {
        assertThat(repository.findById(PaymentId.newId())).isEmpty();
    }

    @Test
    void persistsStatChangesAndIncrementsVersion() {
        Payment payment = newPayment();
        repository.save(payment);

        Payment loaded = repository.findById(payment.id()).orElseThrow();
        loaded.authorize("psp-123", T1);
        repository.save(loaded);

        Payment reloaded = repository.findById(payment.id()).orElseThrow();
        assertThat(reloaded.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(reloaded.pspReference()).isEqualTo("psp-123");
        assertThat(reloaded.updatedAt()).isEqualTo(T1);
        assertThat(reloaded.version()).isEqualTo(1L);
    }

    @Test
    void persistsPendingConfirmationStatus() {
        Payment payment = newPayment();
        payment.markPendingConfirmation(T1);

        repository.save(payment);

        assertThat(repository.findById(payment.id()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING_CONFIRMATION);
    }

    @Test
    void persistsFailureReason() {
        Payment payment = newPayment();
        payment.fail("card_declined", T1);
        repository.save(payment);

        Payment loaded = repository.findById(payment.id()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(loaded.failureReason()).isEqualTo("card_declined");
    }

    @Test
    void rejectsSaveOfStaleAggregate() {
        Payment payment = newPayment();
        repository.save(payment);

        Payment first = repository.findById(payment.id()).orElseThrow();
        Payment second = repository.findById(payment.id()).orElseThrow();

        first.authorize("psp-1", T1);
        repository.save(first);

        second.fail("declined", T1);
        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(ConcurrentPaymentModificationException.class);

        Payment stored = repository.findById(payment.id()).orElseThrow();
        assertThat(stored.status()).isEqualTo(PaymentStatus.AUTHORIZED);
    }

    @Test
    void databaseRejectsNonPositiveAmount() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO payment (id, merchant_id, amount_minor, currency, status, created_at, updated_at, version) "
                + "VALUES (RANDOM_UUID(), 'm', 0, 'EUR', 'CREATED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsUnknownStatus() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO payment (id, merchant_id, amount_minor, currency, status, created_at, updated_at, version) "
                        + "VALUES (RANDOM_UUID(), 'm', 10, 'EUR', 'WHATEVER', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- refunds -----------------

    /** A captured payment of 1999 EUR, saved */
    private Payment savedCapturedPayment() {
        Payment payment = newPayment();
        payment.authorize("fake", T1);
        payment.capture(T1);
        repository.save(payment);
        return repository.findById(payment.id()).orElseThrow();
    }

}