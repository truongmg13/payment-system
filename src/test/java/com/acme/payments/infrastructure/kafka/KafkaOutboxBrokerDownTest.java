package com.acme.payments.infrastructure.kafka;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.service.AuthorizePaymentService;
import com.acme.payments.application.service.CapturePaymentService;
import com.acme.payments.application.service.CreatePaymentService;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.infrastructure.outbox.OutboxRelay;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** With no broker reachable, nothing is lost: the event stays in the outbox and the failure is recorded */
@SpringBootTest(properties = {
        "payments.events.publisher=kafka",
        "payments.events.kafka.create-topic=false",
        "spring.kafka.bootstrap-servers=localhost:1",
        "spring.kafka.producer.properties.max.block.ms=500",
        "spring.kafka.producer.properties.delivery.timeout.ms=2000",
        "spring.kafka.producer.properties.request.timeout.ms=1000",
        "payments.events.kafka.send-timeout=3s"
})
class KafkaOutboxBrokerDownTest {

    @Autowired CreatePaymentService createPayment;
    @Autowired OutboxRelay relay;
    @Autowired JdbcTemplate jdbc;

    @Test
    void anEventStayUnpublishedAndTheFailureIsRecorded() {
        // Other tests share this database and leave unpublished events behind. The relay takes the
        // oldest first, so without this the event below could be outside the batch it looks at.
        jdbc.update("UPDATE outbox_event SET published_at = CURRENT_TIMESTAMP WHERE published_at IS NULL");
        PaymentId id = createPayment.create(
                new CreatePaymentCommand("m-" + UUID.randomUUID(), "k-" + UUID.randomUUID(), 900, "EUR")
        ).payment().id();

        int published = relay.publishPending();
        relay.publishPending();

        assertThat(published).isZero();
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT published_at, attempts, last_error FROM outbox_event WHERE aggregate_id = ?",
                id.value()
        );
        assertThat(row.get("published_at")).isNull();
        assertThat(((Number) row.get("attempts")).intValue()).isGreaterThanOrEqualTo(2);
        assertThat((String) row.get("last_error")).contains("EventPublishException");
    }

}
