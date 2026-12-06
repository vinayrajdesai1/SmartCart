package com.smartcart.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration
public class AppConfig {

    /**
     * Every "now" in the app comes from this clock, never from the database.
     * Tests replace it with a clock they can move forward (e.g. to expire a hold).
     */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    /**
     * Background jobs (flash-sale hold expiry, SSE heartbeats, rate-limit cleanup).
     * Tests switch them off and call the jobs directly, so timing is deterministic.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "smartcart.scheduling.enabled", havingValue = "true", matchIfMissing = true)
    static class SchedulingConfig {
    }
}
