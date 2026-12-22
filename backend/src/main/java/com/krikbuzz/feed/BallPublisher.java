package com.krikbuzz.feed;

/**
 * Receives each stored ball in-process. Phase 3 attaches the WebSocket hub here.
 * Implementations must not block the simulator for a long time.
 */
public interface BallPublisher {

    void publish(BallView ball);
}
