package com.acme.payments.application.service;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.command.CreatePaymentResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Not transactional on purpose: every request commits for real, so the database unique
 * constraint is what decides the winner.
 */
@SpringBootTest
class CreatePaymentConcurrencyTest {

    public static final int THREADS = 12;

    @Autowired
    CreatePaymentService service;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void concurrentRequestWithTheSameKeyCreateExactlyOnePayment() throws Exception {
        String merchant = "m-" + UUID.randomUUID();
        var command = new CreatePaymentCommand(merchant, "key-" + UUID.randomUUID(), 4200, "EUR");
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<CreatePaymentResult>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Callable<CreatePaymentResult> task = () -> {
                ready.countDown();
                go.await();
                return service.create(command);
            };
            futures.add(pool.submit(task));
        }

        ready.await();
        go.countDown();

        List<CreatePaymentResult> results = new ArrayList<>();
        for (Future<CreatePaymentResult> f : futures) {
            results.add(f.get()); // any exception here fail the test
        }
        pool.shutdown();

        Set<String> paymentIds = results.stream()
                .map(r -> r.payment().id().toString())
                .collect(Collectors.toSet());
        assertThat(paymentIds.size()).isEqualTo(1);
        assertThat(results.stream().filter(r -> !r.replayed())).hasSize(1);
        assertThat(results.stream().filter(CreatePaymentResult::replayed)).hasSize(THREADS - 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE merchant_id = ?", Integer.class, merchant))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_key WHERE merchant_id = ?", Integer.class, merchant))
                .isEqualTo(1);
        // The losers rolled back, and their events went with them: one payment, one event.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?",
                Integer.class, results.getFirst().payment().id().value())).isEqualTo(1);
    }

}
