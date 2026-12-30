package com.acme.payments.infrastructure.outbox;

import com.acme.payments.application.port.EventMessage;
import com.acme.payments.application.port.EventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Stand-in for the broker: only logs. Active when {@code payments.events.publisher=logging} which is
 * also the default when the setting is missing (tests, or running without kafka)
 */
@Component
@ConditionalOnProperty(name = "payments.events.publisher", havingValue = "logging", matchIfMissing = true)
public class LoggingEventPublisher implements EventPublisher {

    public static final Logger log = LoggerFactory.getLogger(LoggingEventPublisher.class);

    @Override
    public void publish(EventMessage message) {
        log.info("Published event id={} type={} aggregate={} payload={}",
                message.id(), message.type(), message.aggregateId(), message.payload());
    }
}
