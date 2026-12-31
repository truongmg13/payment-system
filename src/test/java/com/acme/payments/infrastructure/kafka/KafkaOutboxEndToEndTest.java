package com.acme.payments.infrastructure.kafka;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.service.AuthorizePaymentService;
import com.acme.payments.application.service.CapturePaymentService;
import com.acme.payments.application.service.CreatePaymentService;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.infrastructure.outbox.OutboxRelay;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole path with the real wiring: a command writes the state and its events, the relay
 * publishes the outbox rows, and an independent consumer reads them from Kafka.
 */
@SpringBootTest(properties = {
        "payments.events.publisher=kafka",
        "payments.events.kafka.topic=payments.events",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
})
@EmbeddedKafka(partitions = 3, topics = "payments.events")
class KafkaOutboxEndToEndTest {

    @Autowired CreatePaymentService createPayment;
    @Autowired AuthorizePaymentService authorizePayment;
    @Autowired CapturePaymentService capturePayment;
    @Autowired OutboxRelay relay;
    @Autowired JdbcTemplate jdbc;
    @Value("${spring.embedded.kafka.brokers}") String brokers;

    private void drain() {
        for (int i = 0; i < 100 && relay.publishPending() > 0; i++) {
            // keep going
        }
    }

    @Test
    void theEventsOfAPaymentReachKafkaInOrderAndAreMarkedPublished() {
        String merchant = "m-" + UUID.randomUUID();
        PaymentId id = createPayment.create(
                new CreatePaymentCommand(merchant, "k-" + UUID.randomUUID(), 4200, "EUR")
        ).payment().id();
        authorizePayment.authorize(merchant, id);
        capturePayment.capture(merchant, id);
        List<UUID> storedIds = jdbc.queryForList(
                "SELECT id FROM outbox_event WHERE aggregate_id = ? ORDER BY seq", UUID.class, id.value()
        );
        assertThat(storedIds).hasSize(3);

        drain();

        List<ConsumerRecord<String, String>> records = KafkaTestSupport.readAll(brokers, "payments.events", n -> false)
                .stream().filter(r -> id.toString().equals(r.key())).toList();

        assertThat(records.stream().map(r -> KafkaTestSupport.header(r, "event-type")).toList())
                .containsExactly("payment.created", "payment.authorized", "payment.captured");
        assertThat(records.stream().map(r -> KafkaTestSupport.header(r, "event-id")).toList())
                .containsExactly(storedIds.stream().map(UUID::toString).toArray(String[]::new));
        assertThat(records.stream().map(ConsumerRecord::partition).distinct()).hasSize(1);
        assertThat(records.getFirst().value()).contains("\"merchantId\":\"" + merchant + "\"");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ? AND published_at IS NULL",
                Integer.class, id.value()
        )).isZero();
    }

}
