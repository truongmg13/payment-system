package com.acme.payments.application.service;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Many simultaneous authorize/capture calls for one payment must all succeed with one outcome */
@SpringBootTest
class AuthorizePaymentConcurrencyTest {

    public static final int THREADS = 10;

    @Autowired
    CreatePaymentService createPayment;

    @Autowired
    AuthorizePaymentService authorizePayment;

    @Autowired
    CapturePaymentService capturePayment;

    @Autowired
    GetPaymentService getPayment;

    private interface Call {
        Payment run() throws Exception;
    }

    private List<Payment> runConcurrently(Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Payment>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return call.run();
            }));
        }
        ready.await();
        go.countDown();
        List<Payment> results = new ArrayList<>();
        for (Future<Payment> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();
        return results;
    }

    @Test
    void concurrentAuthorizeAndCaptureEndInASingleConsistentOutcome() throws Exception {
        String merchant = "m-" + UUID.randomUUID();
        var id = createPayment.create(
                new CreatePaymentCommand(merchant, "k-" + UUID.randomUUID(), 2500, "EUR")
        ).payment().id();

        List<Payment> authorized = runConcurrently(() -> authorizePayment.authorize(merchant, id));

        assertThat(authorized).allMatch(p -> p.status() == PaymentStatus.AUTHORIZED);
        assertThat(authorized.stream().map(Payment::pspReference).distinct()).hasSize(1);

        List<Payment> captured = runConcurrently(() -> capturePayment.capture(merchant, id));

        assertThat(captured).allMatch(p -> p.status() == PaymentStatus.CAPTURED);
        Payment stored = getPayment.get(merchant, id);
        assertThat(stored.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(stored.pspReference()).isEqualTo(authorized.getFirst().pspReference());
    }

    @Test
    void concurrentAuthorizeAfterAnUnknownOutcomeResolvesToOneAuthorization() throws Exception {
        String merchant = "m-" + UUID.randomUUID();
        var id = createPayment.create(
                new CreatePaymentCommand(merchant, "k-" + UUID.randomUUID(), 408, "EUR")
        ).payment().id();

        assertThat(authorizePayment.authorize(merchant, id).status()).isEqualTo(PaymentStatus.PENDING_CONFIRMATION);

        List<Payment> results = runConcurrently(() -> authorizePayment.authorize(merchant, id));

        assertThat(results).allMatch(p -> p.status() == PaymentStatus.AUTHORIZED);
        assertThat(results.stream().map(Payment::pspReference).distinct()).hasSize(1);

    }

}
