package com.krikbuzz.sim;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Simulator settings from application.yml (prefix app.simulator).
 */
@Component
@ConfigurationProperties(prefix = "app.simulator")
public class SimulatorProperties {

    /** Delay between balls per match, in milliseconds. Default 3000 (one ball every 3 s). */
    private long tickMs = 3000;

    /** Seed for the deterministic ball distribution. */
    private long seed = 20260101L;

    /** When false, the demo simulator does not start on boot. */
    private boolean enabled = true;

    public long getTickMs() {
        return tickMs;
    }

    public void setTickMs(long tickMs) {
        this.tickMs = tickMs;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
