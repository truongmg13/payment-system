package com.acme.payments.application.service;

import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;

import java.util.function.Supplier;

/** Re-runs a unit of work (one fresh transaction per run) when another request won the optimistic lock */
final class ConcurrencyRetry {

    public static final int MAX_ATTEMPTS = 3;

    private ConcurrencyRetry() {

    }

    static <T> T run(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return work.get();
            } catch (ConcurrentPaymentModificationException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

}
