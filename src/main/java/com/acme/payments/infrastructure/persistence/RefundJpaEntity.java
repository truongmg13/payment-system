package com.acme.payments.infrastructure.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** Persistence model of a refund, owned by {@link PaymentJpaEntity} */
@Entity
@Table(name = "refund")
class RefundJpaEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private PaymentJpaEntity payment;

    @Column(name = "merchant_id", nullable = false)
    private String merchantId;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false)
    private String status;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RefundJpaEntity() { /* For JPA */ }

    RefundJpaEntity(UUID id, String merchantId, String idempotencyKey, long amountMinor, String status,
                    String failureReason, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.idempotencyKey = idempotencyKey;
        this.amountMinor = amountMinor;
        this.status = status;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    void attachTo(PaymentJpaEntity payment) {
        this.payment = payment;
    }

    void applyState(String status, String failureReason, Instant updatedAt) {
        this.status = status;
        this.failureReason = failureReason;
        this.updatedAt = updatedAt;
    }

    UUID getId() { return id; }
    String getIdempotencyKey() { return idempotencyKey; }
    long getAmountMinor() { return amountMinor; }
    String getStatus() { return status; }
    String getFailureReason() { return failureReason; }
    Instant getCreatedAt() { return createdAt; }
    Instant getUpdatedAt() { return updatedAt; }

}
