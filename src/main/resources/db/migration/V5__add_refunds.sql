-- Refunds. The payment row carries the running totals, so that
-- (1) the database itself refuses a refund total above the captured amount, and
-- (2) every refund change modifies the payment row, which makes optimistic locking
--     reliably detect two requests that changed the same payment concurrently
ALTER TABLE payment ADD COLUMN refunded_minor BIGINT NOT NULL DEFAULT 0;
ALTER TABLE payment ADD COLUMN refunded_pending_minor BIGINT NOT NULL DEFAULT 0;
ALTER TABLE payment ADD CONSTRAINT ck_payment_refund_totals
    CHECK (payment.refunded_minor >= 0 AND payment.refunded_pending_minor >= 0
        AND payment.refunded_minor + payment.refunded_pending_minor <= amount_minor);

ALTER TABLE payment DROP CONSTRAINT ck_payment_status;
ALTER TABLE payment ADD CONSTRAINT ck_payment_status
    CHECK ( status IN ('CREATED', 'PENDING_CONFIRMATION', 'AUTHORIZED', 'CAPTURED',
                       'PARTIALLY_REFUNDED', 'REFUNDED', 'FAILED', 'VOIDED') );

CREATE TABLE refund(
    id              UUID                     NOT NULL,
    payment_id      UUID                     NOT NULL,
    merchant_id     VARCHAR(64)              NOT NULL, -- same as the payment's: let the key be unique per merchant
    idempotency_key VARCHAR(128)             NOT NULL, -- the client's Idempotency-Key for this refund request
    amount_minor    BIGINT                   NOT NULL,
    status          VARCHAR(32)              NOT NULL,
    failure_reason  VARCHAR(255),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_refund PRIMARY KEY (id),
    CONSTRAINT fk_refund_payment FOREIGN KEY (payment_id) REFERENCES payment (id),
    CONSTRAINT uq_refund_idempotency UNIQUE (merchant_id, idempotency_key),
    CONSTRAINT ck_refund_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT ck_refund_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED'))
);

CREATE INDEX idx_refund_payment ON refund (payment_id);