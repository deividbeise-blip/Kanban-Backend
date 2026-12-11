package br.com.devbeise.spring_boot_kanban.mcp;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpRateLimiterTest {

    private static final Instant START = Instant.parse("2026-12-10T12:00:00Z");

    @Test
    void allowsUpToTheLimitPerMinuteThenRefusesWithRetryAfter() {
        McpRateLimiter limiter = limiterAt(START, 60);

        for (int i = 0; i < 60; i++) {
            assertTrue(limiter.tryAcquire(1L).allowed(), "request " + (i + 1));
        }
        McpRateLimiter.Decision refused = limiter.tryAcquire(1L);

        assertFalse(refused.allowed());
        assertEquals(60, refused.retryAfterSeconds());
    }

    @Test
    void countsEachTokenSeparately() {
        McpRateLimiter limiter = limiterAt(START, 1);

        assertTrue(limiter.tryAcquire(1L).allowed());
        assertTrue(limiter.tryAcquire(2L).allowed());
        assertFalse(limiter.tryAcquire(1L).allowed());
    }

    @Test
    void newWindowStartsAfterOneMinute() {
        McpRateLimiter limiter = limiterAt(START, 1);
        assertTrue(limiter.tryAcquire(1L).allowed());
        assertFalse(limiter.tryAcquire(1L).allowed());

        limiter.clock = Clock.fixed(START.plus(Duration.ofSeconds(45)), ZoneOffset.UTC);
        assertEquals(15, limiter.tryAcquire(1L).retryAfterSeconds());

        limiter.clock = Clock.fixed(START.plus(Duration.ofMinutes(1)), ZoneOffset.UTC);
        assertTrue(limiter.tryAcquire(1L).allowed());
    }

    private static McpRateLimiter limiterAt(Instant now, int limit) {
        McpRateLimiter limiter = new McpRateLimiter(limit);
        limiter.clock = Clock.fixed(now, ZoneOffset.UTC);
        return limiter;
    }
}
