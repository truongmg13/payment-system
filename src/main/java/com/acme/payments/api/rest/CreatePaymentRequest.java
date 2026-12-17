package com.acme.payments.api.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** @param amountMinor amount in minor units (e.g. cents): 1250 = 12.50 EUR */
public record CreatePaymentRequest(
        @Positive long amountMinor,
        @NotBlank @Size(min = 3, max = 3) String currency
) {
}
