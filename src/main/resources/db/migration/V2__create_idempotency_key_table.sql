-- One row per (merchant, Idempotency-key). Written in the SAME transaction as the payment,
-- so the key and payment either both exist or neither does.
CREATE TABLE idempotency_key (
    merchant_id VARCHAR(64) NOT NULL ,
    idempotency_key VARCHAR(128) NOT NULL ,
    request_hash VARCHAR(64) NOT NULL ,
    payment_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL ,
    CONSTRAINT pk_idempotency_key PRIMARY KEY (merchant_id, idempotency_key),
    CONSTRAINT fk_idempotency_key_payment FOREIGN KEY (payment_id) REFERENCES payment (id)
);

CREATE INDEX idx_idempotency_key_created_at ON idempotency_key (created_at);