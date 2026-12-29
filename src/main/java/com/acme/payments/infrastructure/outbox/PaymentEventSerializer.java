package com.acme.payments.infrastructure.outbox;

import com.acme.payments.domain.model.PaymentEvent;
import com.acme.payments.domain.model.PaymentEvent.*;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a domain event into the message other systems receive. The JSON is an explicit,
 * flat contract written here by hand, so renaming a domain class or field can never change
 * what consumers see by accident.
 */
class PaymentEventSerializer {

    // Dedicated mapper: the published format does not depend on the application's web JSON settings.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Serialized(String type, String payload) {}

    public Serialized serialize(UUID eventId, PaymentEvent event) {
        String type = typeOf(event);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId.toString());
        body.put("type", type);
        body.put("paymentId", event.paymentId().toString());
        body.put("occurredAt", event.occurredAt().toString());
        addDetails(event, body);

        return new Serialized(type, JSON.writeValueAsString(body));
    }

    private static String typeOf(PaymentEvent event) {
        return switch (event) {
            case PaymentCreated e -> "payment.created";
            case PaymentAuthorized e -> "payment.authorized";
            case PaymentAuthorizationFailed e -> "payment.authorization_failed";
            case PaymentOutcomeUncertain e -> "payment.outcome_uncertain";
            case PaymentCaptured e -> "payment.captured";
            case PaymentVoided e -> "payment.voided";
            case RefundRequested e -> "payment.refund_requested";
            case PaymentRefunded e -> "payment.refunded";
            case RefundFailed e -> "payment.refund_failed";
        };
    }

    private static void addDetails(PaymentEvent event, Map<String, Object> body) {
        switch (event) {
            case PaymentCreated e -> {
                body.put("merchantId", e.merchantId());
                body.put("amountMinor", e.amount().amountMinor());
                body.put("currency", e.amount().currency().getCurrencyCode());
            }
            case PaymentAuthorized e -> body.put("pspReference", e.pspReference());
            case PaymentAuthorizationFailed e -> body.put("reason", e.reason());
            case PaymentOutcomeUncertain e -> {}
            case PaymentCaptured e -> {}
            case PaymentVoided e -> {}
            case RefundRequested e -> {
                body.put("refundId", e.refundId().toString());
                body.put("amountMinor", e.amountMinor());
            }
            case PaymentRefunded e -> {
                body.put("refundId", e.refundId().toString());
                body.put("amountMinor", e.amountMinor());
                body.put("totalRefundedMinor", e.totalRefundedMinor());
            }
            case RefundFailed e -> {
                body.put("refundId", e.refundId().toString());
                body.put("reason", e.reason());
            }
        }
    }
}
