-- A payment whose PSP authorization outcome is unknown is kept in PENDING_CONFIRMATION.
ALTER TABLE payment DROP CONSTRAINT ck_payment_status;
ALTER TABLE payment ADD CONSTRAINT ck_payment_status
    CHECK (status IN ('CREATED', 'PENDING_CONFIRMATION', 'AUTHORIZED', 'CAPTURED', 'FAILED', 'VOIDED'));