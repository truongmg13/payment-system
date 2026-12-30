package com.acme.payments.infrastructure.kafka;

import com.acme.payments.application.exception.EventPublishException;
import com.acme.payments.application.port.EventMessage;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talk to real kafka broker that runs inside the test JVM (no Docker needed) */
@EmbeddedKafka(partitions = 3, topics = KafkaEventPublisherTest.TOPIC)
class KafkaEventPublisherTest {

    static final String TOPIC = "payments.events.publisher-test";

    private static KafkaEventPublisher publisher(String bootstrapServers, Duration sendTimeout, String maxBlockMs) {
        return publisher(bootstrapServers, sendTimeout, maxBlockMs, Map.of());
    }

    private static KafkaEventPublisher publisher(String bootstrapServers, Duration sendTimeout,
                                                            String maxBlockMs, Map<String, Object> extraProducerConfig) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlockMs);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, "3000");
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, "1500");
        config.putAll(extraProducerConfig);
        KafkaTemplate<String, String> template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(config));
        return new KafkaEventPublisher(
                template,
                new KafkaEventsProperties(TOPIC, sendTimeout, false, 3, (short) 1)
        );
    }

    private static String brokers(EmbeddedKafkaBroker broker) {
        return broker.getBrokersAsString();
    }

    private static EventMessage event(UUID aggregateId, String type, String payload) {
        return new EventMessage(UUID.randomUUID(), aggregateId, type, payload, Instant.parse("2026-01-01T10:00:00Z"));
    }

    @Test
    void aMessageArrivesWithKeyPayloadAndHeaders(EmbeddedKafkaBroker broker) {
        KafkaEventPublisher publisher = publisher(brokers(broker), Duration.ofSeconds(10), "5000");
        EventMessage message = event(UUID.randomUUID(), "payment.captured", "{\"amountMinor\": 1250}");

        publisher.publish(message);

        List<ConsumerRecord<String, String>> records = KafkaTestSupport.readAll(brokers(broker), TOPIC, n -> false)
                .stream().filter(r -> message.aggregateId().toString().equals(r.key()))
                .toList();

        assertThat(records).singleElement().satisfies(r -> {
            assertThat(r.key()).isEqualTo(message.aggregateId().toString());
            assertThat(r.value()).isEqualTo("{\"amountMinor\": 1250}");
            assertThat(KafkaTestSupport.header(r, "event-id")).isEqualTo(message.id().toString());
            assertThat(KafkaTestSupport.header(r, "event-type")).isEqualTo("payment.captured");
            assertThat(KafkaTestSupport.header(r, "occurred-at")).isEqualTo("2026-01-01T10:00:00Z");
            assertThat(r.timestamp()).isEqualTo(message.occurredAt().toEpochMilli());
        });
    }

    @Test
    void theEventsOfOnePaymentStayInOrderInOnePartition(EmbeddedKafkaBroker broker) {
        KafkaEventPublisher publisher = publisher(brokers(broker), Duration.ofSeconds(10), "5000");
        List<UUID> payments = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        int perPayment = 15;
        for (int i = 0; i < perPayment; i++) {
            for (UUID payment : payments) {
                publisher.publish(event(payment, "payment.step", "{\"n\":" + i + "}"));
            }
        }

        List<ConsumerRecord<String, String>> all = KafkaTestSupport.readAll(brokers(broker), TOPIC, n -> false)
                .stream().filter(r -> payments.stream().anyMatch(
                        p -> p.toString().equals(r.key())
                )).toList();

        assertThat(all).hasSize(payments.size() * perPayment);
        for (UUID payment : payments) {
            List<ConsumerRecord<String, String>> mine = all.stream().filter(r -> r.key().equals(payment.toString())).toList();
            assertThat(mine.stream().map(ConsumerRecord::partition).distinct())
                    .as("partitions of %s", payment)
                    .hasSize(1);
            assertThat(mine.stream().map(ConsumerRecord::value).toList())
                    .as("order of %s", payment)
                    .isEqualTo(IntStream.range(0, perPayment).mapToObj(i  -> "{\"n\":" + i + "}").toList());
        }
    }

    @Test
    void aRecordThatIsTooLargeIsReportedAsAPublishFailure(EmbeddedKafkaBroker broker) {
        // A record larger than max.request.size: the client refuses it right away. The
        // acknowledgement-failure and timeout paths are covered in KafkaEventPublisherFailureTest
        KafkaEventPublisher publisher = publisher(brokers(broker), Duration.ofSeconds(5), "5000",
                Map.of(ProducerConfig.MAX_REQUEST_SIZE_CONFIG, 1000));
        EventMessage tooBig = event(UUID.randomUUID(), "payment.created", "x".repeat(5000));

        assertThatThrownBy(() -> publisher.publish(tooBig))
                .isInstanceOf(EventPublishException.class)
                .hasMessageContaining(tooBig.id().toString())
                .hasRootCauseExactlyInstanceOf(RecordTooLargeException.class);

    }

    @Test
    void anUnreachableBrokerIsReportedQuicklyAsAPublishFailure() {
        KafkaEventPublisher publisher = publisher("localhost:1", Duration.ofSeconds(3), "800");

        long start = System.nanoTime();
        assertThatThrownBy(() -> publisher.publish(event(UUID.randomUUID(), "payment.created", "{}")))
                .isInstanceOf(EventPublishException.class)
                .hasMessageContaining("payment.created")
                .hasCauseInstanceOf(Exception.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));

    }

}
