package com.krikbuzz.chat;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * In-memory sliding-window rate limiter (default 5 messages per 10 s per user).
 * Every attempt is counted, including blocked ones. Users are independent.
 * The clock is injected so tests can move time forward.
 *
 * <p>Idle users are removed from the map at most once per window, so the map
 * stays small on a long-running server.</p>
 */
@Component
public class ChatRateLimiter {

    private final ChatProperties properties;
    private final Clock clock;
    private final Map<Long, Deque<Long>> attemptsByUser = new ConcurrentHashMap<>();
    private final AtomicLong lastSweepMillis = new AtomicLong(-1);

    public ChatRateLimiter(ChatProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public Decision tryAcquire(Long userId) {
        long now = clock.millis();
        long windowMs = Math.max(1, properties.getWindowMs());
        int max = Math.max(1, properties.getMaxMessages());
        Decision[] result = new Decision[1];
        attemptsByUser.compute(userId, (key, existing) -> {
            Deque<Long> attempts = existing == null ? new ArrayDeque<>() : existing;
            while (!attempts.isEmpty() && attempts.peekFirst() <= now - windowMs) {
                attempts.pollFirst();
            }
            // Count every attempt, including blocked ones.
            attempts.addLast(now);
            int count = attempts.size();
            if (count <= max) {
                result[0] = new Decision(true, 0);
            } else {
                // Need count <= max - 1 before the next attempt is allowed.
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

    /** Removes users whose newest attempt is already outside the window. */
    private void sweepIdle(long now, long windowMs) {
        long last = lastSweepMillis.get();
        if (last >= 0 && now - last < windowMs) {
            return;
        }
        if (!lastSweepMillis.compareAndSet(last, now)) {
            return;
        }
        long cutoff = now - windowMs;
        for (Long key : attemptsByUser.keySet()) {
            attemptsByUser.computeIfPresent(key, (userId, attempts) ->
                    attempts.isEmpty() || attempts.peekLast() <= cutoff ? null : attempts);
        }
    }

    /** Number of users currently tracked. Used by tests. */
    int trackedUsers() {
        return attemptsByUser.size();
    }

    public record Decision(boolean allowed, long retryAfterMs) {
    }
}
