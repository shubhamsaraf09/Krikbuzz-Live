package com.krikbuzz.commentary;

import java.time.Clock;

/**
 * Simple thread-safe token bucket. Capacity and refill rate are both
 * callsPerMinute, so a burst of callsPerMinute is allowed and then one token
 * returns every 60 s / callsPerMinute.
 */
public final class TokenBucket {

    private final Clock clock;
    private final int callsPerMinute;
    private double tokens;
    private long lastRefillMillis;

    public TokenBucket(Clock clock, int callsPerMinute) {
        this.clock = clock;
        this.callsPerMinute = Math.max(0, callsPerMinute);
        this.tokens = this.callsPerMinute;
        this.lastRefillMillis = clock.millis();
    }

    public synchronized boolean tryAcquire() {
        if (callsPerMinute <= 0) {
            return false;
        }
        long now = clock.millis();
        long elapsed = Math.max(0, now - lastRefillMillis);
        if (elapsed > 0) {
            double perMillis = callsPerMinute / 60_000.0;
            tokens = Math.min(callsPerMinute, tokens + elapsed * perMillis);
            lastRefillMillis = now;
        }
        if (tokens >= 1.0) {
            tokens -= 1.0;
            return true;
        }
        return false;
    }
}
