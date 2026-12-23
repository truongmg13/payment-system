package com.acme.payments.infrastructure.outbox;

import com.acme.payments.application.port.EventMessage;
import com.acme.payments.application.port.EventPublisher;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for the broker: remembers what it received and can be told to fail for a payment */
class RecordingEventPublisher implements EventPublisher {

    final List<EventMessage> published = new CopyOnWriteArrayList<>();
    private final Set<UUID> failingAggregates = ConcurrentHashMap.newKeySet();

    @Override
    public void publish(EventMessage message) {
        if (failingAggregates.contains(message.aggregateId())) {
            throw new IllegalStateException("broker down");
        }
        published.add(message);
    }

    void failFor(UUID aggregateId) {
        failingAggregates.add(aggregateId);
    }

    void stopFailing() {
        failingAggregates.clear();
    }

    List<String> typesPublishedFor(UUID aggregateId) {
        return published.stream().filter(m -> m.aggregateId().equals(aggregateId))
                .map(EventMessage::type)
                .toList();
    }
}
