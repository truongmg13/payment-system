package com.acme.payments.infrastructure.kafka;

import com.acme.payments.application.exception.EventPublishException;
import com.acme.payments.application.port.EventMessage;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.NotEnoughReplicasException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The ways a send can fail, one by one, with a stand-in for the Kafka client. A real broker cannot
 * easily be made to fail in each of these ways on demand.
 */
class KafkaEventPublisherFailureTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);

    private KafkaEventPublisher publisher(Duration sendTimeout) {
        return new KafkaEventPublisher(kafka, new KafkaEventsProperties("payments.events", sendTimeout, false, 3, (short) 1));
    }

    private static EventMessage message() {
        return new EventMessage(UUID.randomUUID(), UUID.randomUUID(), "payment.refunded", "{}", Instant.now());
    }

    @Test
    void aBrokerErrorAfterTheSendWasAcceptedIsReportedWithItsOriginalCause() {
        var error = new NotEnoughReplicasException("only 1 of 3 replicas in sync");
        when(kafka.send(anyRecord())).thenReturn(CompletableFuture.failedFuture(error));

        assertThatThrownBy(() -> publisher(Duration.ofSeconds(2)).publish(message()))
                .isInstanceOf(EventPublishException.class)
                .hasCause(error); // the real cause, not an ExecutionException wrapper
    }

    @Test
    void noAcknowledgementWithinTheSendTimeoutIsAFailureNotAHang() {
        when(kafka.send(anyRecord())).thenReturn(new CompletableFuture<>()); // never completes

        long start = System.nanoTime();
        assertThatThrownBy(() -> publisher(Duration.ofMillis(300)).publish(message()))
                .isInstanceOf(EventPublishException.class)
                .hasCauseInstanceOf(TimeoutException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void anErrorThrownStraightFromSendIsReportedToo() {
        var error = new KafkaException("Send failed");
        when(kafka.send(anyRecord())).thenThrow(error);

        assertThatThrownBy(() -> publisher(Duration.ofSeconds(2)).publish(message()))
                .isInstanceOf(EventPublishException.class)
                .hasCause(error);
    }

    @Test
    void anInterruptedPublisherReportsFailureAndKeepsTheInterruptFlag() {
        when(kafka.send(anyRecord())).thenReturn(new CompletableFuture<>());
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> publisher(Duration.ofSeconds(5)).publish(message()))
                    .isInstanceOf(EventPublishException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted(); // clear the flag for other tests
        }
    }

    private static ProducerRecord<String, String> anyRecord() {
        return any();
    }

}
