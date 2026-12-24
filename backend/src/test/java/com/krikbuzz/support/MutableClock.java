package com.krikbuzz.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Test clock that only moves when a test advances it. */
public class MutableClock extends Clock {

    private final ZoneId zone;
    private volatile long millis;

    public MutableClock(long millis) {
        this(millis, ZoneOffset.UTC);
    }

    public MutableClock(long millis, ZoneId zone) {
        this.millis = millis;
        this.zone = zone;
    }

    public void advance(Duration duration) {
        this.millis += duration.toMillis();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        return new MutableClock(millis, newZone);
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(millis);
    }

    @Override
    public long millis() {
        return millis;
    }
}
