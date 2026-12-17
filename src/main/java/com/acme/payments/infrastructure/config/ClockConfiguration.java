package com.acme.payments.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Configuration
class ClockConfiguration {

    /** Single time source so tests can replace it. Truncated to millis: what the database stores */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), ChronoUnit.MILLIS.getDuration());
    }

}
