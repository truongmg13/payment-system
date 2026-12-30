package com.acme.payments.application.service;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.command.RefundPaymentCommand;
import com.acme.payments.application.command.RefundPaymentResult;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;
import com.acme.payments.domain.exception.RefundExceedsRefundableAmountException;
import com.acme.payments.domain.model.RefundStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/** The invariant under pressure: never refund (or reserve) more than was captured */
@SpringBootTest
class RefundConcurrencyTest {

    public static final int THREADS = 10;

    @Autowired CreatePaymentService createPayment;
    @Autowired AuthorizePaymentService authorizePayment;
    @Autowired CapturePaymentService capturePayment;
    @Autowired RefundPaymentService refundPayment;
    @Autowired JdbcTemplate jdbc;

    private final String merchant = "m-" + UUID.randomUUID();

    private PaymentId capturePayment(long amountMinor) {
        PaymentId id = createPayment.create(new CreatePaymentCommand(
                merchant, "k-" + UUID.randomUUID(), amountMinor, "EUR"
        )).payment().id();
        authorizePayment.authorize(merchant, id);
        capturePayment.capture(merchant, id);
        return id;
    }

    /** Runs the commands at the same moment; every outcome is returned, success or exception */
    private List<Object> runTogether(List<RefundPaymentCommand> commands) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(commands.size());
        CountDownLatch ready = new CountDownLatch(commands.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<RefundPaymentResult>> futures = new ArrayList<>();
        for (RefundPaymentCommand command : commands) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return refundPayment.refund(command);
            }));
        }
        ready.await();
        go.countDown();
        List<Object> outcomes = new ArrayList<>();
        for (Future<RefundPaymentResult> f : futures) {
            try {
                outcomes.add(f.get());
            } catch (ExecutionException e) {
                outcomes.add(e.getCause());
            }
        }
        pool.shutdown();
        return outcomes;
    }

    @Test
    void theSameRequestSentManyTimesAtOnceRefundsOnce() throws Exception {
        PaymentId id = capturePayment(1_000);
        List<RefundPaymentCommand> commands = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            commands.add(new RefundPaymentCommand(merchant, id, "same-key", 300));
        }

        List<Object> outcomes = runTogether(commands);
        assertThat(outcomes).allSatisfy(o -> assertThat(o).isInstanceOf(RefundPaymentResult.class)); // none failed
        List<RefundPaymentResult> results = outcomes.stream().map(RefundPaymentResult.class::cast).toList();
        assertThat(results.stream().map(r -> r.refund().id()).distinct()).hasSize(1);
        assertThat(results).allMatch(r -> r.refund().status() == RefundStatus.SUCCEEDED);
        assertThat(results.stream().filter(r -> !r.replayed())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refund WHERE payment_id = ?", Integer.class, id.value()))
                .isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT refunded_minor, refund_pending_minor FROM payment WHERE id = ?", id.value()))
                .containsEntry("refunded_minor", 300L)
                .containsEntry("refund_pending_minor", 0L);
    }

    @Test
    void manyDifferentRefundsAtOnceNeverAddUpToMoreThanWasCaptured() throws Exception {
        PaymentId id = capturePayment(1_000);
        List<RefundPaymentCommand> commands = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            commands.add(new RefundPaymentCommand(merchant, id, "key-" + id, 300)); // ten of 300 against 1_000
        }

        List<Object> outcomes = runTogether(commands);

        // A request may succeed, be told there is not enough left, or be told to retry after losing
        // too many races: nothing else may happen
        assertThat(outcomes).allSatisfy(o -> {
            assertThat(o).isInstanceOfAny(
                    RefundPaymentResult.class,
                    RefundExceedsRefundableAmountException.class,
                    ConcurrentPaymentModificationException.class
            );
        });

        // Whatever the interleaving, the books balance and never exceed the captured amount
        long succeeded = sumOfRefunds(id, "SUCCEEDED");
        long pending = sumOfRefunds(id, "PENDING");
        assertThat(succeeded + pending).isBetween(300L, 900L).isEqualTo((succeeded + pending) / 300 * 300);
        assertThat(jdbc.queryForMap("SELECT refunded_minor, refund_pending_minor FROM payment WHERE id = ?", id.value()))
                .containsEntry("refunded_minor", succeeded)
                .containsEntry("refund_pending_minor", pending);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refund WHERE payment_id = ? AND status <> 'FAILED'",
                Integer.class, id.value())).isLessThanOrEqualTo(3);
    }

    private long sumOfRefunds(PaymentId id, String status) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount_minor), 0) FROM refund WHERE payment_id = ? AND status = ?",
                Long.class, id.value(), status);
    }


}
