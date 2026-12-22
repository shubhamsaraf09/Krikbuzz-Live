package com.krikbuzz.ws;

import com.krikbuzz.feed.BallView;

/**
 * Fan-out hub for live match messages. The in-memory implementation is used now;
 * a Redis pub/sub implementation can replace it without changing the WebSocket handler.
 */
public interface MatchHub {

    /** Publish one stored ball to every subscriber of that match. Must not block. */
    void publish(BallView ball);

    /**
     * Subscribe a client to a match.
     *
     * <p>since == null: live only, starting after the current latest seq.<br>
     * since >= 0: replay every ball with seq > since in order, then switch to live,
     * with no gaps and no duplicates.</p>
     */
    Subscription subscribe(String matchId, Integer since, BallSink sink);
}
