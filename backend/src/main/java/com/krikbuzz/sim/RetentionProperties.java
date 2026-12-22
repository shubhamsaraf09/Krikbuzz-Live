package com.krikbuzz.sim;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Retention settings from application.yml (prefix app.retention).
 */
@Component
@ConfigurationProperties(prefix = "app.retention")
public class RetentionProperties {

    /** How often the cleanup runs, in milliseconds. Default 3600000 (hourly). */
    private long intervalMs = 3_600_000L;

    /** Wait before the first cleanup, in milliseconds. Default 60000. */
    private long initialDelayMs = 60_000L;

    /** Number of latest innings kept per match. Default 3. */
    private int keepInnings = 3;

    public long getIntervalMs() {
        return intervalMs;
    }

    public void setIntervalMs(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {
        this.initialDelayMs = initialDelayMs;
    }

    public int getKeepInnings() {
        return keepInnings;
    }

    public void setKeepInnings(int keepInnings) {
        this.keepInnings = keepInnings;
    }
}
