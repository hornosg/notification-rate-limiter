package com.iol.notification.domain.service;

import com.iol.notification.domain.model.RateLimitKey;
import com.iol.notification.domain.model.RateLimitResult;
import com.iol.notification.domain.model.RateLimitRule;
import com.iol.notification.domain.port.RateLimitStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pure unit tests for the Sliding Window Counter algorithm.
 *
 * Time is fully controlled via Clock.fixed(). The store is mocked so these tests
 * exercise only the interpolation logic and rule resolution, not persistence.
 */
@ExtendWith(MockitoExtension.class)
class SlidingWindowRateLimiterTest {

    @Mock
    private RateLimitStore store;

    private static final RateLimitKey KEY =
            new RateLimitKey("acme", "project-a", "/api/v1/notifications");

    // Snap to a clean window boundary: epoch second 3600 = start of window 3600..3659
    private static final long WINDOW_START  = 3600L;
    private static final long WINDOW_SECONDS = 60L;

    // 30 s into the window → elapsed fraction = 0.5
    private static final long NOW = WINDOW_START + 30;

    private SlidingWindowRateLimiter limiterWith(long limit, RateLimitStore s) {
        RateLimitRule rule = new RateLimitRule("acme", "project-a", "/api/v1/notifications", limit, WINDOW_SECONDS);
        Clock clock = Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
        return new SlidingWindowRateLimiter(s, List.of(rule), clock);
    }

    // ---- basic allow / block -----------------------------------------------

    @Test
    void allowedWhenBelowLimit() {
        // prevCount=0, currentCount=3, estimate=0*0.5+3=3, limit=10 → allowed
        when(store.get(anyString(), eq(WINDOW_START - WINDOW_SECONDS))).thenReturn(0L);
        when(store.incrementAndGet(anyString(), eq(WINDOW_START))).thenReturn(3L);

        RateLimitResult result = limiterWith(10, store).check(KEY);

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(7L);
    }

    @Test
    void allowedAtExactLimit() {
        // estimate = 0*0.5 + 10 = 10, limit = 10 → allowed (estimate <= limit)
        when(store.get(anyString(), anyLong())).thenReturn(0L);
        when(store.incrementAndGet(anyString(), anyLong())).thenReturn(10L);

        RateLimitResult result = limiterWith(10, store).check(KEY);

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(0L);
    }

    @Test
    void blockedWhenOverLimit() {
        // estimate = 0*0.5 + 11 = 11, limit = 10 → blocked
        when(store.get(anyString(), anyLong())).thenReturn(0L);
        when(store.incrementAndGet(anyString(), anyLong())).thenReturn(11L);

        RateLimitResult result = limiterWith(10, store).check(KEY);

        assertThat(result.allowed()).isFalse();
        assertThat(result.remaining()).isEqualTo(0L);
    }

    // ---- interpolation math -------------------------------------------------

    @Test
    void interpolationWeightsPrevWindowCorrectly() {
        // 30 s into a 60-s window → elapsedFraction=0.5
        // prevCount=8, currentCount=2 → estimate = 8*0.5 + 2 = 6.0 → allowed for limit=10
        when(store.get(anyString(), eq(WINDOW_START - WINDOW_SECONDS))).thenReturn(8L);
        when(store.incrementAndGet(anyString(), eq(WINDOW_START))).thenReturn(2L);

        RateLimitResult result = limiterWith(10, store).check(KEY);

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(4L); // 10 - 6 = 4
    }

    @Test
    void blockedByPrevWindowContribution() {
        // 10 s into window → elapsedFraction ≈ 0.167
        // prevCount=10, currentCount=2 → estimate = 10*0.833 + 2 ≈ 10.33 → blocked for limit=10
        long nowAt10s = WINDOW_START + 10;
        Clock clock = Clock.fixed(Instant.ofEpochSecond(nowAt10s), ZoneOffset.UTC);
        RateLimitRule rule = new RateLimitRule("acme", "project-a", "/api/v1/notifications", 10, WINDOW_SECONDS);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(store, List.of(rule), clock);

        when(store.get(anyString(), eq(WINDOW_START - WINDOW_SECONDS))).thenReturn(10L);
        when(store.incrementAndGet(anyString(), eq(WINDOW_START))).thenReturn(2L);

        RateLimitResult result = limiter.check(KEY);

        assertThat(result.allowed()).isFalse();
    }

    @Test
    void atWindowStartPrevWindowFullyContributes() {
        // now = WINDOW_START (0 s elapsed) → elapsedFraction = 0.0
        // prevCount=10, currentCount=1 → estimate = 10*1.0 + 1 = 11 → blocked for limit=10
        Clock clock = Clock.fixed(Instant.ofEpochSecond(WINDOW_START), ZoneOffset.UTC);
        RateLimitRule rule = new RateLimitRule("acme", "project-a", "/api/v1/notifications", 10, WINDOW_SECONDS);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(store, List.of(rule), clock);

        when(store.get(anyString(), eq(WINDOW_START - WINDOW_SECONDS))).thenReturn(10L);
        when(store.incrementAndGet(anyString(), eq(WINDOW_START))).thenReturn(1L);

        assertThat(limiter.check(KEY).allowed()).isFalse();
    }

    @Test
    void atWindowEndPrevWindowContributesNothing() {
        // now = WINDOW_START + 59 → elapsedFraction ≈ 0.983
        // prevCount=100, currentCount=1 → estimate = 100*0.017 + 1 ≈ 2.7 → allowed for limit=10
        long nowAt59s = WINDOW_START + 59;
        Clock clock = Clock.fixed(Instant.ofEpochSecond(nowAt59s), ZoneOffset.UTC);
        RateLimitRule rule = new RateLimitRule("acme", "project-a", "/api/v1/notifications", 10, WINDOW_SECONDS);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(store, List.of(rule), clock);

        when(store.get(anyString(), eq(WINDOW_START - WINDOW_SECONDS))).thenReturn(100L);
        when(store.incrementAndGet(anyString(), eq(WINDOW_START))).thenReturn(1L);

        assertThat(limiter.check(KEY).allowed()).isTrue();
    }

    // ---- fail-open ----------------------------------------------------------

    @Test
    void failOpenOnStoreException() {
        when(store.get(anyString(), anyLong())).thenThrow(new RuntimeException("Redis down"));

        RateLimitResult result = limiterWith(10, store).check(KEY);

        assertThat(result.allowed()).isTrue();
        // failOpen() sets all numeric fields to 0
        assertThat(result.limit()).isEqualTo(0L);
    }

    // ---- rule specificity ---------------------------------------------------

    @Test
    void mostSpecificRuleWins() {
        // Two rules match: wildcard (limit=3) and exact (limit=10). Exact must win.
        RateLimitRule wildcard = new RateLimitRule("*", "*", "/**", 3, WINDOW_SECONDS);
        RateLimitRule exact    = new RateLimitRule("acme", "project-a", "/api/v1/notifications", 10, WINDOW_SECONDS);
        Clock clock = Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
        SlidingWindowRateLimiter limiter =
                new SlidingWindowRateLimiter(store, List.of(wildcard, exact), clock);

        when(store.get(anyString(), anyLong())).thenReturn(0L);
        when(store.incrementAndGet(anyString(), anyLong())).thenReturn(5L);

        // With limit=10, 5 requests → allowed. With limit=3, they would be blocked.
        RateLimitResult result = limiter.check(KEY);
        assertThat(result.allowed()).isTrue();
        assertThat(result.limit()).isEqualTo(10L);
    }

    // ---- response fields ----------------------------------------------------

    @Test
    void responseContainsCorrectResetAndRetryAfter() {
        when(store.get(anyString(), anyLong())).thenReturn(0L);
        when(store.incrementAndGet(anyString(), anyLong())).thenReturn(1L);

        RateLimitResult result = limiterWith(10, store).check(KEY);

        long expectedReset = WINDOW_START + WINDOW_SECONDS; // 3660
        assertThat(result.resetEpoch()).isEqualTo(expectedReset);
        assertThat(result.retryAfterSeconds()).isEqualTo(expectedReset - NOW); // 30 s
    }
}
