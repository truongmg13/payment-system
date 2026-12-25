package com.acme.payments.infrastructure.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistence model. Kept separate from the domain {@code Payment} on purpose */
@Entity
@Table(name = "payment")
class PaymentJpaEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private String merchantId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "psp_reference")
    private String pspReference;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Running totals kept on the payment row */
    @Column(name = "refunded_minor", nullable = false)
    private long refundedMinor;

    @Column(name = "refund_pending_minor", nullable = false)
    private long refundPendingMinor;

    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    @OrderBy("createdAt ASC, id ASC")
    private List<RefundJpaEntity> refunds = new ArrayList<>();

    /** Managed by Hibernate: incremented on every update, checked on write */
    @Version
    private long version;

    protected PaymentJpaEntity() {}

    PaymentJpaEntity(UUID id, String merchantId, long amountMinor,
                     String currency, String status, String pspReference,
                     String failureReason, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.pspReference = pspReference;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** Copies the fields that can change after creation. */
    void applyMutableState(String status, String pspReference, String failureReason,
                           long refundedMinor, long refundPendingMinor, Instant updatedAt) {
        this.status = status;
        this.pspReference = pspReference;
        this.failureReason = failureReason;
        this.updatedAt = updatedAt;
        this.refundedMinor = refundedMinor;
        this.refundPendingMinor = refundPendingMinor;
    }

    void addRefund(RefundJpaEntity refund) {
        refund.attachTo(this);
        refunds.add(refund);
    }

    UUID getId() { return id; }
    String getMerchantId() { return merchantId; }
    long getAmountMinor() { return amountMinor; }
    String getCurrency() { return currency; }
    String getStatus() { return status; }
    String getPspReference() { return pspReference; }
    String getFailureReason() { return failureReason; }
    Instant getCreatedAt() { return createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
    Long getVersion() { return version; }
    List<RefundJpaEntity> getRefunds() { return refunds; }

}
