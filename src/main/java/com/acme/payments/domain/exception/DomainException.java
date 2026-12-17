package com.acme.payments.domain.exception;

/**
 * Base class for violations of a business rule. Carries no framework dependency.
 */
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }

}
