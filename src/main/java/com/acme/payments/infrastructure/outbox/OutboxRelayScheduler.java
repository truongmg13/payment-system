package com.acme.payments.infrastructure.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Polls the outbox. Switch off with {@code payments.outbox.relay.enabled=false}
 * (tests do, and call {@link OutboxRelay#publishPending()} themselves).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "payments.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

    private static final int MAX_RUNS_PER_POLL = 100;

    private final OutboxRelay relay;

    OutboxRelayScheduler(OutboxRelay relay) {
        this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${payments.outbox.relay.poll-interval:500ms}")
    void poll() {
        // Each run publishes at most one event per payment, so keep going while there is work.
        for (int run = 0; run < MAX_RUNS_PER_POLL; run++) {
            if (relay.publishPending() == 0) {
                return;
            }
        }
    }
}
