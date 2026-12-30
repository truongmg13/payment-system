package com.acme.payments.application.exception;

/**
 * The broker did not accept an event (unreachable, timed out, rejected). The outbox relay keeps the
 * event and tries again later, so this is a normal, expected failure, not a bug.
 */
public class EventPublishException extends RuntimeException {

    public EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }

}
