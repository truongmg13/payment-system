package com.acme.payments.application.command;

import java.util.Locale;
import java.util.Objects;

public record CreatePaymentCommand(
        String merchantId,
        String idempotencyKey,
        long amountMinor,
        String currency
) {

    public CreatePaymentCommand {
        currency = Objects.requireNonNull(currency, "currency").trim().toUpperCase();
    }

    /**
     * Fingerprint of the business content of the request. The same idempotency-key must always
     * come with the same fingerprint; the merchant and the key themselves are the lookup key.
     */
    public String requestFingerprint() {
        return amountMinor + "|" + currency;
    }
}
