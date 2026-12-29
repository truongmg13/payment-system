package com.acme.payments.api.rest;

import jakarta.validation.constraints.Positive;

/** @param amountMinor amount to return, in minor units (e.g. cents): 250 = 2.50 EUR */
public record CreateRefundRequest(@Positive long amountMinor) {
}
