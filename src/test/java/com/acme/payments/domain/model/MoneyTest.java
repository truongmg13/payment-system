package com.acme.payments.domain.model;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;


class MoneyTest {

    @Test
    void createsFromMinorUnitsAndCurrencyCode() {
        Money money = Money.of(1250, "EUR");
        assertThat(money.amountMinor()).isEqualTo(1250);
        assertThat(money.currency().getCurrencyCode()).isEqualTo("EUR");
    }

    @Test
    void rejectZeroAndNegativeAmounts() {
        assertThatThrownBy(() -> Money.of(0, "EUR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Amount must be strictly positive");

        assertThatThrownBy(() -> Money.of(-100, "EUR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Amount must be strictly positive");
    }

    @Test
    void rejectsUnknownCurrency() {
        assertThatThrownBy(() -> Money.of(100, "XYZ"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void equalityIsByValue() {
        assertThat(Money.of(1250, "EUR")).isEqualTo(Money.of(1250, "EUR"));
        assertThat(Money.of(1250, "USD")).isNotEqualTo(Money.of(1250, "EUR"));
    }

}