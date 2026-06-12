package com.iol.notification.infrastructure.config;

import com.iol.notification.domain.model.RateLimitRule;
import com.iol.notification.domain.port.RateLimitStore;
import com.iol.notification.domain.port.RateLimiterUseCase;
import com.iol.notification.domain.service.SlidingWindowRateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.List;

/**
 * Wires the domain service to its dependencies.
 *
 * {@link SlidingWindowRateLimiter} has no Spring annotations — it is pure Java.
 * Spring learns about it only through this @Configuration class. This is intentional:
 * the domain is framework-agnostic; only infrastructure knows about Spring.
 */
@Configuration
@EnableConfigurationProperties(RateLimiterProperties.class)
@EnableScheduling
public class RateLimiterConfig {

    @Bean
    public List<RateLimitRule> rateLimitRules(RateLimiterProperties props) {
        return props.getRules().stream()
                .map(r -> new RateLimitRule(
                        r.getTenant(),
                        r.getProject(),
                        r.getPath(),
                        r.getLimit(),
                        r.getWindowSeconds()))
                .toList();
    }

    @Bean
    public RateLimiterUseCase rateLimiterUseCase(RateLimitStore store,
                                                  List<RateLimitRule> rateLimitRules) {
        // Clock.systemUTC() is injected (not called inline inside the algorithm)
        // so tests can replace it with Clock.fixed() to control time deterministically.
        return new SlidingWindowRateLimiter(store, rateLimitRules, Clock.systemUTC());
    }
}
