package com.lasttrainhome.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
    private final InstantSource time = now::get;
    private final Clock clock = time.withZone(ZoneOffset.UTC);

    @Test
    void allowsTheLimitInEachWindow() {
        RateLimiter limiter = new RateLimiter(2, 10, clock);
        assertTrue(limiter.tryRequest("a").isEmpty());
        assertTrue(limiter.tryRequest("a").isEmpty());
        now.set(Instant.EPOCH.plusSeconds(45));
        assertEquals(OptionalLong.of(15), limiter.tryRequest("a"));
        assertTrue(limiter.tryRequest("b").isEmpty());
        now.set(Instant.EPOCH.plusSeconds(60));
        assertTrue(limiter.tryRequest("a").isEmpty());
    }

    @Test
    void countsRequestsFromManyThreadsExactly() {
        RateLimiter limiter = new RateLimiter(100, 10, clock);
        assertEquals(100, IntStream.range(0, 5_000).parallel().filter(i -> limiter.tryRequest("a").isEmpty()).count());
    }

    @Test
    void remembersALimitedNumberOfKeysAndForgetsOldOnes() {
        RateLimiter limiter = new RateLimiter(5, 3, clock);
        IntStream.range(0, 3).forEach(i -> assertTrue(limiter.tryRequest("key" + i).isEmpty()));
        assertTrue(limiter.tryRequest("another").isPresent());
        assertTrue(limiter.tryRequest("key0").isEmpty(), "known keys still work");
        now.set(Instant.EPOCH.plus(Duration.ofMinutes(1)));
        assertTrue(limiter.tryRequest("another").isEmpty());
    }
}
