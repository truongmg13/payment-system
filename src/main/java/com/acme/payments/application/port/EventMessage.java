package com.acme.payments.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * An event on its way out. {@code id} is stable across redeliveries: consumers use it to
 * ignore duplicates.
 *
 * @param payload JSON document
 */
public record EventMessage(UUID id, UUID aggregateId, String type, String payload, Instant occurredAt) {}
