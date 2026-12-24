package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.support.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenBucketTest {

    @Test
    void allowsABurstThenRefillsAtTheConfiguredRate() {
        MutableClock clock = new MutableClock(1_000_000);
        TokenBucket bucket = new TokenBucket(clock, 20);
        for (int i = 0; i < 20; i++) {
            assertThat(bucket.tryAcquire()).isTrue();
        }
        assertThat(bucket.tryAcquire()).isFalse();

        // 20 per minute: 3 seconds returns one token.
        clock.advance(Duration.ofSeconds(3));
        assertThat(bucket.tryAcquire()).isTrue();
        assertThat(bucket.tryAcquire()).isFalse();

        // Never refills above the capacity.
        clock.advance(Duration.ofHours(1));
        for (int i = 0; i < 20; i++) {
            assertThat(bucket.tryAcquire()).isTrue();
        }
        assertThat(bucket.tryAcquire()).isFalse();
    }

    @Test
    void zeroCallsPerMinuteDisablesLlmCalls() {
        TokenBucket bucket = new TokenBucket(new MutableClock(1_000_000), 0);
        assertThat(bucket.tryAcquire()).isFalse();
    }
}
