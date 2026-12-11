package br.com.devbeise.spring_boot_kanban.mcp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window rate limit per personal access token (default: 60 MCP requests per minute).
 *
 * No scheduler and no database: a window is reset lazily on the first request after it ends, and
 * expired windows are dropped only when the map grows past {@link #MAX_TRACKED_TOKENS}. Being in
 * memory, the limit is per application instance, which is enough for a single small instance.
 */
@Component
public class McpRateLimiter {

    static final int MAX_TRACKED_TOKENS = 10_000;
    private static final long WINDOW_MILLIS = Duration.ofMinutes(1).toMillis();

    private final int requestsPerMinute;
    private final ConcurrentHashMap<Long, Window> windows = new ConcurrentHashMap<>();
    // Not a bean: replaced only by unit tests.
    Clock clock = Clock.systemUTC();

    public McpRateLimiter(@Value("${app.mcp.rate-limit.requests-per-minute:60}") int requestsPerMinute) {
        this.requestsPerMinute = requestsPerMinute;
    }

    /** Result of a check. When refused, retryAfterSeconds says when the current window ends. */
    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    private record Window(long startMillis, int count) {
    }

    public int requestsPerMinute() {
        return requestsPerMinute;
    }

    public Decision tryAcquire(Long tokenId) {
        long now = clock.millis();
        Window window = windows.compute(tokenId, (id, current) ->
                current == null || now - current.startMillis() >= WINDOW_MILLIS
                        ? new Window(now, 1)
                        : new Window(current.startMillis(), current.count() + 1));

        if (windows.size() > MAX_TRACKED_TOKENS) {
            windows.entrySet().removeIf(entry -> now - entry.getValue().startMillis() >= WINDOW_MILLIS);
        }

        if (window.count() <= requestsPerMinute) {
            return new Decision(true, 0);
        }
        long remainingMillis = window.startMillis() + WINDOW_MILLIS - now;
        return new Decision(false, Math.max(1, (remainingMillis + 999) / 1000));
    }
}
