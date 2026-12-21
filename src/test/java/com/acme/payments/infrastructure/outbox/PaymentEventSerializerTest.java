package com.acme.payments.infrastructure.outbox;

import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Money;
import com.acme.payments.domain.model.PaymentEvent;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.acme.payments.domain.model.PaymentEvent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the published event contract: names and fields consumers depend on.
 */
class PaymentEventSerializerTest {

    public static final Instant AT = Instant.parse("2026-01-01T10:00:00Z");

    private final PaymentEventSerializer serializer = new PaymentEventSerializer();
    private final JsonMapper json = JsonMapper.builder().build();
    private final PaymentId paymentId = PaymentId.newId();
    private final UUID eventId = UUID.randomUUID();

    @SuppressWarnings("unchecked")
    private Map<String, Object> payloadOf(PaymentEvent event) {
        return json.readValue(serializer.serialize(eventId, event).payload(), Map.class);
    }

    @Test
    void createdEventCarriesMerchantAndAmount() {
        var event = new PaymentCreated(paymentId, "merchant-1", Money.of(1250, "EUR"), AT);

        assertThat(serializer.serialize(eventId, event).type()).isEqualTo("payment.created");
        assertThat(payloadOf(event)).containsExactly(
                Map.entry("eventId", eventId.toString()),
                Map.entry("type", "payment.created"),
                Map.entry("paymentId", paymentId.toString()),
                Map.entry("occurredAt", "2026-01-01T10:00:00Z"),
                Map.entry("merchantId", "merchant-1"),
                Map.entry("amountMinor", 1250),
                Map.entry("currency", "EUR")
        );
    }

    @Test
    void authorizedEventCarriesThePspReference() {
        var event = new PaymentAuthorized(paymentId, "psp-1", AT);

        assertThat(serializer.serialize(eventId, event).type()).isEqualTo("payment.authorized");
        assertThat(payloadOf(event)).containsEntry("pspReference", "psp-1");
    }

    @Test
    void failedEventCarriesTheReason() {
        var event = new PaymentAuthorizationFailed(paymentId, "card_declined", AT);

        assertThat(serializer.serialize(eventId, event).type()).isEqualTo("payment.authorization_failed");
        assertThat(payloadOf(event)).containsEntry("reason", "card_declined");
    }

    @Test
    void eventsWithoutExtraDataHaveOnlyTheCommonFields() {
        assertThat(serializer.serialize(eventId, new PaymentOutcomeUncertain(paymentId, AT)).type())
                .isEqualTo("payment.outcome_uncertain");
        assertThat(serializer.serialize(eventId, new PaymentCaptured(paymentId, AT)).type())
                .isEqualTo("payment.captured");
        assertThat(serializer.serialize(eventId, new PaymentVoided(paymentId, AT)).type())
                .isEqualTo("payment.voided");
        assertThat(payloadOf(new PaymentCaptured(paymentId, AT)).keySet())
                .containsExactly("eventId", "type", "paymentId", "occurredAt");

    }

}