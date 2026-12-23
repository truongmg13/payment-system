package com.acme.payments.application.port;

/**
 * Outbound port to the message broker. Delivery is at-least-once: the same message can be
 * published again after a crash or a fail acknowledgement, so consumers must de-duplicate
 * on {@link EventMessage#id()};
 */
public interface EventPublisher {

    /** @throws RuntimeException if the broker did not accept the message; it will be retried later */
    void publish(EventMessage message);
}
