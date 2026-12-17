CREATE TABLE payment (
    id      UUID NOT NULL ,
    merchant_id VARCHAR(64) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    psp_reference VARCHAR(128),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT pk_payment PRIMARY KEY (id),
    CONSTRAINT ck_payment_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT ck_payment_status CHECK (status in ('CREATED', 'AUTHORIZED', 'CAPTURED', 'VOIDED', 'FAILED'))
);

CREATE INDEX idx_payment_status_updated_at ON payment (status, updated_at);