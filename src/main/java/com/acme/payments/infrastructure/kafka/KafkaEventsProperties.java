package com.acme.payments.infrastructure.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings for publishing domain events to Kafka ({@code payments.events.kafka.*})
 *
 * @param topic         one topic for all payment events; the record key is the payment id, so the
 *                      events of one payment stay in order inside one partition
 * @param sendTimeout   how long to wait for the broker's acknowledgement before giving up (the relay
 *                      then retries the event later)
 * @param createTopic   create the topic at startup if it is missing (convenient locally; in
 *                      production topics are usually managed outside the application)
 * @param partitions    only used when the topic is created here
 * @param replicas      only used when the topic is created here
 */
@ConfigurationProperties("payments.events.kafka")
record KafkaEventsProperties(
        @DefaultValue("payments.events") String topic,
        @DefaultValue("10s")Duration sendTimeout,
        @DefaultValue("true") boolean createTopic,
        @DefaultValue("3") int partitions,
        @DefaultValue("1") short replicas) {
}
