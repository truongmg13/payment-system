package com.acme.payments.infrastructure.outbox;

import com.acme.payments.application.port.EventMessage;
import com.acme.payments.application.port.EventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Publishes outbox events that have not been published yet.
 *
 * <p>Guarantees:
 * <ul>
 *     <li><b>At-least-once</b>: an event is marked published only after the broker accepted it.
 *          A crash in between means it is published again, so consumers de-duplicate on the event id</li>
 *     <li><b>Per-payment order</b>: only the OLDEST unpublished event of each payment is eligible.
 *          A later event can never overtake an earlier one, even when the earlier one failed or is being
 *          published by another relay instance right now.</li>
 *     <li><b>Several relays can run at once</b>: rows are claimed with {@code FOR UPDATE SKIP LOCKED}
 *          so instances never wait for each other and never publish the same row at the same time.</li>
 *     <li><b>Failures stay local</b>: a failing event is counted and retried on the next run; it
 *          blocks only the later events of its own payment, not other payments.</li>
 * </ul>
 * One run handlers one event per payment, so a backlog is drained by running repeatedly
 * (the scheduler does this)
 * </p>
 */
@Component
public class OutboxRelay {

    public static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcClient jdbc;
    private final EventPublisher publisher;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final String selectSql;

    public OutboxRelay(JdbcClient jdbc, EventPublisher publisher, TransactionTemplate tx, Clock clock,
                       @Value("${payments.outbox.relay.batch-size:50}") int batchSize) {
        this.jdbc = jdbc;
        this.publisher = publisher;
        this.tx = tx;
        this.clock = clock;
        // batchSize is a validated int from configuration, never user input
        this.selectSql = """
                SELECT o.id, o.aggregate_id, o.event_type, o.payload, o.occurred_at
                FROM outbox_event o
                WHERE o.published_at IS NULL
                    AND NOT EXISTS (SELECT 1 FROM outbox_event earlier
                                    WHERE earlier.aggregate_id = o.aggregate_id
                                      AND earlier.published_at is NULL
                                      AND earlier.seq < o.seq)
                ORDER BY o.seq
                FETCH FIRST %d ROWS ONLY
                FOR UPDATE SKIP LOCKED
                """.formatted(batchSize);
    }

    /** Runs a batch in its own transaction and returns how many events were published */
    public int publishPending() {
        Integer published = tx.execute(status -> publishBatch());
        return published == null ? 0 : published;
    }

    private int publishBatch() {
        List<EventMessage> batch = jdbc.sql(selectSql)
                .query((rs, rowNum) -> new EventMessage(
                        rs.getObject("id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant()
                ))
                .list();

        int published = 0;
        for (EventMessage message : batch) {
            try {
                publisher.publish(message);
            } catch (RuntimeException e) {
                log.warn("Publishing outbox event {} ({}) failed, will retry: {}",
                        message.id(), message.type(), e.toString());
                recordFailure(message, e);
                continue;
            }
            markPublished(message);
            published++;
        }

        return published;
    }

    private void markPublished(EventMessage message) {
        jdbc.sql("UPDATE outbox_event SET published_at = :now WHERE id = :id")
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("id", message.id())
                .update();
    }

    private void recordFailure(EventMessage message, RuntimeException error) {
        String text = error.toString();
        jdbc.sql("UPDATE outbox_event SET attempts = attempts + 1, last_error = :error WHERE id = :id")
                .param("error", text.length() > 500 ? text.substring(0, 500) : text)
                .param("id", message.id())
                .update();
    }
}
