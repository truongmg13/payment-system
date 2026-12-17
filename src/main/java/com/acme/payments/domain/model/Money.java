package com.acme.payments.domain.model;

import java.util.Currency;
import java.util.Objects;

/**
 * Amount in minor units (e.g. cents) to avoid any floating-point or rounding issue.
 * Immutable value object; strictly positive for a payment
 */
public record Money(long amountMinor, Currency currency) {

    public Money {
        Objects.requireNonNull(currency, "currency");
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Amount must be strictly positive, got " + amountMinor);
        }
    }

    public static Money of(long amountMinor, String currencyCode) {
        return new Money(amountMinor, Currency.getInstance(currencyCode));
    }

    @Override
    public String toString() {
        return amountMinor + " " + currency.getCurrencyCode() + " (minor units)";
    }
}
