package com.acme.payments.application.exception;

/** Lost a race: another request stored the same (merchant, idempotency-key) first. */
public class IdempotencyRecordAlreadyExistsException extends RuntimeException {

    public IdempotencyRecordAlreadyExistsException(String merchantId, String idempotencyKey) {
        super("Idempotency key already used by merchant %s: %s".formatted(merchantId, idempotencyKey));
    }
}
