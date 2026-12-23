package com.acme.payments.infrastructure.outbox;

import com.acme.payments.domain.model.PaymentEvent;
import com.acme.payments.infrastructure.outbox.PaymentEventSerializer.Serialized;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Writes domain events to outbox table. It MUST run inside the transaction that changes
 * the aggregate (propagation MANDATORY): that is the whole point of the pattern. If the
 * transaction rolls back, the events vanish with the state change; if it commits, both exist.
 */
@Component
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final PaymentEventSerializer serializer = new PaymentEventSerializer();

    public OutboxWriter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(List<PaymentEvent> events) {
        for (PaymentEvent event : events) {
            UUID eventId = UUID.randomUUID();
            Serialized message = serializer.serialize(eventId, event);
            jdbc.sql("""
                    INSERT INTO outbox_event (id, aggregate_id, event_type, payload, occurred_at)
                    VALUES (:id, :aggregateId, :type, :payload, :occurredAt)
                    """)
                    .param("id", eventId)
                    .param("aggregateId", event.paymentId().value())
                    .param("type", message.type())
                    .param("payload", message.payload())
                    .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                    .update();
        }
    }
}
