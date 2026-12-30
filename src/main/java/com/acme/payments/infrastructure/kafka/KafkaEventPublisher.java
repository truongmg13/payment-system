package com.acme.payments.infrastructure.kafka;

import com.acme.payments.application.exception.EventPublishException;
import com.acme.payments.application.port.EventMessage;
import com.acme.payments.application.port.EventPublisher;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes outbox events to kafka
 *
 * <p>What a consumer receives:</p>
 * <ul>
 *     <li>key: the payment id. Kafka keeps records with the same key in order, so the events of
 *          one payment arrive in the order they happened.</li>
 *     <li>value: the event payload (JSON), exactly as stored in the outbox</li>
 *     <li>headers: {@code event-id} (stable across redeliveries: de-duplicate on it),
 *          {@code event-type} (for example {@code payment.captured}) and {@code occurred-at}</li>
 * </ul>
 *
 * <p>{@link #publish} waits for the broker's acknowledgement (producer {@code acks=all} with
 * idempotence), and throws if it does not come: the relay then keeps the event and retries. If the
 * acknowledgement is lost after Kafka stored the record, the retry stores it again, which is the
 * at-lesat-once behavior consumers already have to handle</p>
 */
@Component
@ConditionalOnProperty(name = "payments.events.publisher", havingValue = "kafka")
class KafkaEventPublisher implements EventPublisher {

    static final String HEADER_EVENT_ID = "event-id";
    static final String HEADER_EVENT_TYPE = "event-type";
    static final String HEADER_OCCURRED_AT = "occurred-at";

    private final KafkaTemplate<String, String> kafka;
    private final KafkaEventsProperties props;

    KafkaEventPublisher(KafkaTemplate<String, String> kafka, KafkaEventsProperties props) {
        this.kafka = kafka;
        this.props = props;
    }

    @Override
    public void publish(EventMessage message) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                props.topic(), null, message.occurredAt().toEpochMilli(),
                message.aggregateId().toString(), message.payload()
        );
        record.headers()
                .add(HEADER_EVENT_ID, utf8(message.id().toString()))
                .add(HEADER_EVENT_TYPE, utf8(message.type()))
                .add(HEADER_OCCURRED_AT, utf8(message.occurredAt().toString()));

        try {
            kafka.send(record).get(props.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure(message, e);
        } catch (ExecutionException e) {
            throw failure(message, e.getCause() != null ? e.getCause() : e);
        } catch (TimeoutException | RuntimeException e) {
            throw failure(message, e);
        }
    }

    private EventPublishException failure(EventMessage message, Throwable cause) {
        return new EventPublishException("kafka did not accept event %s (%s) for payment %s on topic %s"
                    .formatted(message.id(), message.type(), message.aggregateId(), props.topic())
                , cause);
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}