package com.lasttrainhome.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts requests per key in fixed windows of a minute.
 *
 * <p>The counts are kept in memory, so each copy of the application counts separately and a restart
 * begins again. The number of keys is limited, so that many addresses cannot use up the memory.
 */
final class RateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final int limit;
    private final int maxKeys;
    private final Clock clock;

    RateLimiter(int limit, int maxKeys, Clock clock) {
        this.limit = limit;
        this.maxKeys = maxKeys;
        this.clock = clock;
    }

    /** Counts a request. Returns how many seconds to wait if there have been too many, or empty. */
    OptionalLong tryRequest(String key) {
        Instant now = clock.instant();
        if (windows.size() >= maxKeys && !windows.containsKey(key)) {
            windows.values().removeIf(window -> window.isOver(now));
            if (windows.size() >= maxKeys) {
                return OptionalLong.of(WINDOW.toSeconds());
            }
        }
        Window window = windows.compute(key, (same, current) ->
                current == null || current.isOver(now) ? new Window(now, 1) : new Window(current.start(), current.count() + 1));
        return window.count() <= limit ? OptionalLong.empty()
                : OptionalLong.of(Math.max(1, Duration.between(now, window.start().plus(WINDOW)).toSeconds()));
    }

    private record Window(Instant start, int count) {

        boolean isOver(Instant now) {
            return !now.isBefore(start.plus(WINDOW));
        }
    }
}
