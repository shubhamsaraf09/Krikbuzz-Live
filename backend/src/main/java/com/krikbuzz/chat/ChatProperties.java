package com.krikbuzz.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Chat settings from application.yml (prefix app.chat). */
@Component
@ConfigurationProperties(prefix = "app.chat")
public class ChatProperties {

    /** Allowed messages per user inside the sliding window. */
    private int maxMessages = 5;

    /** Sliding window length in milliseconds. */
    private long windowMs = 10_000;

    /** Number of recent messages sent on WebSocket connect. */
    private int recentLimit = 50;

    /** Latest messages kept per match by retention. */
    private int keepMessages = 500;

    public int getMaxMessages() {
        return maxMessages;
    }

    public void setMaxMessages(int maxMessages) {
        this.maxMessages = maxMessages;
    }

    public long getWindowMs() {
        return windowMs;
    }

    public void setWindowMs(long windowMs) {
        this.windowMs = windowMs;
    }

    public int getRecentLimit() {
        return recentLimit;
    }

    public void setRecentLimit(int recentLimit) {
        this.recentLimit = recentLimit;
    }

    public int getKeepMessages() {
        return keepMessages;
    }

    public void setKeepMessages(int keepMessages) {
        this.keepMessages = keepMessages;
    }
}
