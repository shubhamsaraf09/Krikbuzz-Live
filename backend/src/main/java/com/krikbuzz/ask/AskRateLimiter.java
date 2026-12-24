package com.krikbuzz.ask;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Sliding-window rate limiter for Ask: default 20 questions per minute per user
 * or IP. Idle keys are swept at most once per window.
 */
@Component
public class AskRateLimiter {

    private final AskProperties properties;
    private final Clock clock;
    private final Map<String, Deque<Long>> attemptsByKey = new ConcurrentHashMap<>();
    private final AtomicLong lastSweepMillis = new AtomicLong(-1);

    public AskRateLimiter(AskProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public Decision tryAcquire(String key) {
        long now = clock.millis();
        long windowMs = Math.max(1, properties.getRateLimitWindowMs());
        int max = Math.max(1, properties.getRateLimitMax());
        Decision[] result = new Decision[1];
        attemptsByKey.compute(key, (k, existing) -> {
            Deque<Long> attempts = existing == null ? new ArrayDeque<>() : existing;
            while (!attempts.isEmpty() && attempts.peekFirst() <= now - windowMs) {
                attempts.pollFirst();
            }
            attempts.addLast(now);
            int count = attempts.size();
            if (count <= max) {
                result[0] = new Decision(true, 0);
            } else {
                int needToExpire = count - (max - 1);
                Iterator<Long> iterator = attempts.iterator();
                long relevant = now;
                for (int i = 0; i < needToExpire && iterator.hasNext(); i++) {
                    relevant = iterator.next();
                }
                long retryAfterMs = Math.max(1, relevant + windowMs - now);
                result[0] = new Decision(false, retryAfterMs);
            }
            return attempts;
        });
        sweepIdle(now, windowMs);
        return result[0];
    }

    private void sweepIdle(long now, long windowMs) {
        long last = lastSweepMillis.get();
        if (last >= 0 && now - last < windowMs) {
            return;
        }
        if (!lastSweepMillis.compareAndSet(last, now)) {
            return;
        }
        long cutoff = now - windowMs;
        for (String key : attemptsByKey.keySet()) {
            attemptsByKey.computeIfPresent(key, (k, attempts) ->
                    attempts.isEmpty() || attempts.peekLast() <= cutoff ? null : attempts);
        }
    }

    public record Decision(boolean allowed, long retryAfterMs) {
    }
}
