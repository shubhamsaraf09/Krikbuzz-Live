package com.krikbuzz.chat;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * In-memory sliding-window rate limiter (default 5 messages per 10 s per user).
 * Every attempt is counted, including blocked ones. Users are independent.
 * The clock is injected so tests can move time forward.
 */
@Component
public class ChatRateLimiter {

    private final ChatProperties properties;
    private final Clock clock;
    private final Map<Long, Deque<Long>> attemptsByUser = new ConcurrentHashMap<>();

    public ChatRateLimiter(ChatProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public Decision tryAcquire(Long userId) {
        long now = clock.millis();
        long windowMs = Math.max(1, properties.getWindowMs());
        int max = Math.max(1, properties.getMaxMessages());
        Deque<Long> attempts =
                attemptsByUser.computeIfAbsent(userId, key -> new ArrayDeque<>());
        synchronized (attempts) {
            while (!attempts.isEmpty() && attempts.peekFirst() <= now - windowMs) {
                attempts.pollFirst();
            }
            // Count every attempt, including blocked ones.
            attempts.addLast(now);
            int count = attempts.size();
            if (count <= max) {
                return new Decision(true, 0);
            }
            // Need count <= max - 1 before the next attempt is allowed.
            int needToExpire = count - (max - 1);
            Iterator<Long> iterator = attempts.iterator();
            long relevant = now;
            for (int i = 0; i < needToExpire && iterator.hasNext(); i++) {
                relevant = iterator.next();
            }
            long retryAfterMs = Math.max(1, relevant + windowMs - now);
            return new Decision(false, retryAfterMs);
        }
    }

    public record Decision(boolean allowed, long retryAfterMs) {
    }
}
