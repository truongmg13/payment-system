package com.acme.payments.application.exception;

/** The idempotency-key was already used with a different request body */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super("Idempotency key '%s' is already used with a different request".formatted(idempotencyKey));
    }
}
