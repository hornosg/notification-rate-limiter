package com.iol.notification.infrastructure.config;

import com.iol.ratelimiter.domain.model.RateLimitRule;
import com.iol.ratelimiter.domain.port.RateLimitStore;
import com.iol.ratelimiter.domain.port.RateLimiterObserver;
import com.iol.ratelimiter.domain.port.RateLimiterUseCase;
import com.iol.ratelimiter.domain.service.SlidingWindowRateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.List;

/**
 * Wires the domain service to its dependencies.
 *
 * {@link SlidingWindowRateLimiter} has no framework annotations — it is pure Java.
 * Spring learns about it only through this @Configuration class. This is intentional:
 * the core is framework-agnostic; only infrastructure knows about Spring.
 *
 * All {@link RateLimiterObserver} beans in the context are auto-injected and passed
 * to the rate limiter. Add implementations (Micrometer, structured logging, etc.)
 * without touching this config.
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
                                                  List<RateLimitRule> rateLimitRules,
                                                  List<RateLimiterObserver> observers) {
        // Clock.systemUTC() is injected (not called inline inside the algorithm)
        // so tests can replace it with Clock.fixed() to control time deterministically.
        return new SlidingWindowRateLimiter(store, rateLimitRules, Clock.systemUTC(), observers);
    }
}
