package com.acme.payments.infrastructure.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Wires the Kafka publisher, only when {@code payments.events.publisher=kafka} */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "payments.events.publisher", havingValue = "kafka")
@EnableConfigurationProperties(KafkaEventsProperties.class)
class KafkaEventsConfiguration {

    /** Spring's KafkaAdmin creates this at startup if it does not exist yet; an existing topic is left alone */
    @Bean
    @ConditionalOnProperty(name = "payments.events.kafka.create-topic", havingValue = "true", matchIfMissing = true)
    NewTopic paymentEventsTopic(KafkaEventsProperties props) {
        return TopicBuilder.name(props.topic())
                .partitions(props.partitions())
                .replicas(props.replicas())
                .build();
    }

}
