package com.acme.payments.infrastructure.outbox;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.port.EventMessage;
import com.acme.payments.application.service.AuthorizePaymentService;
import com.acme.payments.application.service.CapturePaymentService;
import com.acme.payments.application.service.CreatePaymentService;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Not transactional on purpose: every call commits for real. The background poller is off
 * (src/test/resources/application.properties); the tests call the relay themselves.
 */
@SpringBootTest
class OutboxIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        RecordingEventPublisher recordingEventPublisher() {
            return new RecordingEventPublisher();
        }
    }

    @Autowired CreatePaymentService createPayment;
    @Autowired AuthorizePaymentService authorizePayment;
    @Autowired CapturePaymentService capturePayment;
    @Autowired PaymentRepository payments;
    @Autowired OutboxRelay relay;
    @Autowired RecordingEventPublisher broker;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private String merchant;

    @BeforeEach
    void setUp() {
        merchant = "m-" + UUID.randomUUID();
        broker.stopFailing();
    }

    private PaymentId newPayment(long amountMinor) {
        return createPayment.create(
                new CreatePaymentCommand(merchant, "k-" + UUID.randomUUID(), amountMinor, "EUR")
        ).payment().id();
    }

    private List<String> storedEventTypes(PaymentId id) {
        return jdbc.queryForList(
                "SELECT event_type FROM outbox_event WHERE aggregate_id = ? ORDER BY seq", String.class, id.value()
        );
    }

    private int countRows(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** Runs the relay until it has nothing left to publish */
    private void drain() {
        for (int i = 0; i < 100 && relay.publishPending() > 0; i++) {
            // keep going
        }
    }

    // ---- events are stored together with the state -------------------

    @Test
    void createAPaymentStoresOneUnpublishedCreatedEvent() {
        PaymentId id = newPayment(1250);

        assertThat(storedEventTypes(id)).containsExactly("payment.created");
        assertThat(countRows("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ? AND published_at IS NULL",
                id.value())).isEqualTo(1);

        String payload = jdbc.queryForObject(
                "SELECT payload FROM outbox_event WHERE aggregate_id = ?", String.class, id.value()
        );
        Map<?, ?> json = JsonMapper.builder().build().readValue(payload, Map.class);
        assertThat(json.get("merchantId")).isEqualTo(merchant);
        assertThat(json.get("amountMinor")).isEqualTo(1250);
        assertThat(json.get("paymentId")).isEqualTo(id.toString());
    }

    @Test
    void theWholeLifecycleIsStoredInOrder() {
        PaymentId id = newPayment(1250);
        authorizePayment.authorize(merchant, id);
        capturePayment.capture(merchant, id);

        assertThat(storedEventTypes(id))
                .containsExactly("payment.created", "payment.authorized", "payment.captured");
    }

    @Test
    void aDeclinedAuthorizationStoresAFailureEvent() {
        PaymentId id = newPayment(666);
        authorizePayment.authorize(merchant, id);

        assertThat(storedEventTypes(id))
                .containsExactly("payment.created", "payment.authorization_failed");
    }

    @Test
    void aUnknownPspOutcomeAndItsResolutionAreBothStored() {
        PaymentId id = newPayment(408);
        authorizePayment.authorize(merchant, id);   // PSP give no answer
        authorizePayment.authorize(merchant, id);   // retry resolves it
        authorizePayment.authorize(merchant, id);   // already authorized: nothing new

        assertThat(storedEventTypes(id))
                .containsExactly("payment.created", "payment.outcome_uncertain", "payment.authorized");
    }

    @Test
    void repeatedRequestsDoNotStoreDuplicateEvents() {
        var key = "k-" + UUID.randomUUID();
        var command = new CreatePaymentCommand(merchant, key, 1000, "EUR");
        PaymentId id = createPayment.create(command).payment().id();
        createPayment.create(command);

        authorizePayment.authorize(merchant, id);
        authorizePayment.authorize(merchant, id);
        capturePayment.capture(merchant, id);
        capturePayment.capture(merchant, id);

        assertThat(storedEventTypes(id))
                .containsExactly("payment.created", "payment.authorized", "payment.captured");
    }

    @Test
    void aRolledBackTransactionLeavesNeitherThePaymentNorItsEvents() {
        PaymentId id = PaymentId.newId();

        tx.executeWithoutResult(status -> {
            payments.save(Payment.create(id, merchant, Money.of(500, "EUR"), Instant.now()));
            status.setRollbackOnly();
        });

        assertThat(countRows("SELECT COUNT(*) FROM payment WHERE id = ?", id.value())).isZero();
        assertThat(countRows("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?", id.value())).isZero();
    }

    // ---- relay -----------------

    @Test
    void theRelayPublishesInOrderMarksEventsPublishedAndNeverRepeatsThem() {
        PaymentId id = newPayment(1250);
        authorizePayment.authorize(merchant, id);
        capturePayment.capture(merchant, id);

        drain();

        assertThat(broker.typesPublishedFor(id.value()))
                .containsExactly("payment.created", "payment.authorized", "payment.captured");
        assertThat(countRows("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ? AND published_at IS NULL", id.value())).isZero();

        int before = broker.published.size();
        assertThat(relay.publishPending()).isZero();
        assertThat(broker.published).hasSize(before);
    }

    @Test
    void aFailingPaymentIsRetriedAndKeepsItsOrderWithoutBlockingOthers() {
        PaymentId broken = newPayment(1250);
        authorizePayment.authorize(merchant, broken);
        PaymentId healthy = newPayment(1250);
        broker.failFor(broken.value());

        drain();

        assertThat(broker.typesPublishedFor(healthy.value())).containsExactly("payment.created");
        assertThat(broker.typesPublishedFor(broken.value())).isEmpty();
        assertThat(countRows("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ? AND attempts >= 1", broken.value()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT last_error FROM outbox_event WHERE aggregate_id = ? AND attempts >= 1",
                String.class, broken.value()
        )).contains("broker down");

        broker.stopFailing();
        drain();

        assertThat(broker.typesPublishedFor(broken.value()))
                .containsExactly("payment.created", "payment.authorized");
    }

    @Test
    void aLaterEventNeverOvertakesAnEarlierOneThatAnotherRelayIsPublishing() throws Exception {
        PaymentId id = newPayment(1250);
        authorizePayment.authorize(merchant, id);
        markOtherPaymentsPublished(id);

        ExecutorService otherRelay = Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(status -> {
                // This transaction plays "relay A": it has claimed ONLY the earliest event of the payment
                // (locked by primary key, so the later event stays free to be taken by someone else)
                Long firstSeq = jdbc.queryForObject(
                        "SELECT MIN(seq) FROM outbox_event WHERE aggregate_id = ?", Long.class, id.value()
                );
                jdbc.queryForList("SELECT id FROM outbox_event WHERE seq = ? FOR UPDATE", UUID.class, firstSeq);

                // "relay B" runs while A still holds it: it must not take the later event
                try {
                    otherRelay.submit(() -> relay.publishPending()).get();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                assertThat(broker.typesPublishedFor(id.value())).isEmpty();
            });
        } finally {
            otherRelay.shutdown();
        }

        drain();
        assertThat(broker.typesPublishedFor(id.value())).containsExactly("payment.created", "payment.authorized");
    }

    @Test
    void severalRelaysRunningTogetherPublishEveryEventExactlyOnce() throws Exception {
        List<PaymentId> ids = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            PaymentId id = newPayment(1000 + i);
            authorizePayment.authorize(merchant, id);
            ids.add(id);
        }

        int relays = 4;
        ExecutorService pool = Executors.newFixedThreadPool(relays);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < relays; i++) {
            futures.add(pool.submit(() -> {
                go.await();
                drain();
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();
        drain(); // pick up anything a relay skipped because another one held its lock at that moment

        for (PaymentId id : ids) {
            assertThat(broker.typesPublishedFor(id.value()))
                    .as("events of %s", id).containsExactly("payment.created", "payment.authorized");
        }
        assertThat(broker.published.stream().map(EventMessage::id).distinct().count())
                .isEqualTo(broker.published.size());

    }

    /**
     * Marks the leftover events of other tests as published (directly in SQL, nothing is sent),
     * so that a relay run only has the given payment to look at.
     */
    private void markOtherPaymentsPublished(PaymentId keep) {
        jdbc.update("UPDATE outbox_event SET published_at = CURRENT_TIMESTAMP WHERE published_at IS NULL "
                    + "AND aggregate_id <> ?", keep.value());
    }

}
