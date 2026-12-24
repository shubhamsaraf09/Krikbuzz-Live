package com.krikbuzz.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.support.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ChatRateLimiterTest {

    private static ChatProperties defaults() {
        return new ChatProperties();
    }

    @Test
    void allowsFiveMessagesAndBlocksTheSixthWithRetryAfter() {
        ChatRateLimiter limiter = new ChatRateLimiter(defaults(), new MutableClock(1_000_000));
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire(7L).allowed()).isTrue();
        }
        ChatRateLimiter.Decision sixth = limiter.tryAcquire(7L);
        assertThat(sixth.allowed()).isFalse();
        assertThat(sixth.retryAfterMs()).isGreaterThan(0);
        assertThat(sixth.retryAfterMs()).isLessThanOrEqualTo(10_000);
    }

    @Test
    void usersAreLimitedIndependently() {
        ChatRateLimiter limiter = new ChatRateLimiter(defaults(), new MutableClock(1_000_000));
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire(1L).allowed()).isTrue();
        }
        assertThat(limiter.tryAcquire(1L).allowed()).isFalse();
        assertThat(limiter.tryAcquire(2L).allowed()).isTrue();
    }

    @Test
    void blockedAttemptsAreCounted() {
        MutableClock clock = new MutableClock(1_000_000);
        ChatRateLimiter limiter = new ChatRateLimiter(defaults(), clock);
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire(3L);
        }
        // Two blocked attempts are recorded too, so they keep the window full.
        assertThat(limiter.tryAcquire(3L).allowed()).isFalse();
        assertThat(limiter.tryAcquire(3L).allowed()).isFalse();
        clock.advance(Duration.ofMillis(9_999));
        assertThat(limiter.tryAcquire(3L).allowed()).isFalse();
    }

    @Test
    void idleUsersAreRemovedFromTheMap() {
        MutableClock clock = new MutableClock(1_000_000);
        ChatRateLimiter limiter = new ChatRateLimiter(defaults(), clock);
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire(1L);
        }
        limiter.tryAcquire(2L);
        assertThat(limiter.trackedUsers()).isEqualTo(2);

        // User 1 stays active, user 2 goes idle. After a full window the sweep runs.
        clock.advance(Duration.ofMillis(10_001));
        assertThat(limiter.tryAcquire(1L).allowed()).isTrue();
        assertThat(limiter.trackedUsers()).isEqualTo(1);
        assertThat(limiter.tryAcquire(2L).allowed()).isTrue();
        assertThat(limiter.trackedUsers()).isEqualTo(2);
    }

    @Test
    void windowSlidesAndAllowsAgainAfterTenSeconds() {
        MutableClock clock = new MutableClock(1_000_000);
        ChatRateLimiter limiter = new ChatRateLimiter(defaults(), clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire(9L).allowed()).isTrue();
        }
        clock.advance(Duration.ofMillis(6_000));
        assertThat(limiter.tryAcquire(9L).allowed()).isFalse();

        // 10 s after the first batch all of those attempts expired.
        clock.advance(Duration.ofMillis(4_001));
        assertThat(limiter.tryAcquire(9L).allowed()).isTrue();
    }
}
