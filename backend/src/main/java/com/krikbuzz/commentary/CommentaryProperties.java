package com.krikbuzz.commentary;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Commentary settings from application.yml (prefix app.commentary). */
@Component
@ConfigurationProperties(prefix = "app.commentary")
public class CommentaryProperties {

    private int queueCapacity = 200;
    private int llmCallsPerMinute = 20;
    private long timeoutMs = 2_000;
    private long backfillIntervalMs = 60_000;
    private long backfillInitialDelayMs = 0;
    private int backfillRecentBalls = 200;

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }

    public int getLlmCallsPerMinute() {
        return llmCallsPerMinute;
    }

    public void setLlmCallsPerMinute(int llmCallsPerMinute) {
        this.llmCallsPerMinute = llmCallsPerMinute;
    }

    public long getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public long getBackfillIntervalMs() {
        return backfillIntervalMs;
    }

    public void setBackfillIntervalMs(long backfillIntervalMs) {
        this.backfillIntervalMs = backfillIntervalMs;
    }

    public long getBackfillInitialDelayMs() {
        return backfillInitialDelayMs;
    }

    public void setBackfillInitialDelayMs(long backfillInitialDelayMs) {
        this.backfillInitialDelayMs = backfillInitialDelayMs;
    }

    public int getBackfillRecentBalls() {
        return backfillRecentBalls;
    }

    public void setBackfillRecentBalls(int backfillRecentBalls) {
        this.backfillRecentBalls = backfillRecentBalls;
    }
}
