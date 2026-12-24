package com.krikbuzz.ws;

import com.krikbuzz.chat.ChatMessageView;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.prediction.LeaderboardEntry;
import java.util.List;

/**
 * Fan-out hub for live match messages. The in-memory implementation is used now;
 * a Redis pub/sub implementation can replace it without changing the WebSocket handler.
 */
public interface MatchHub {

    /** Publish one stored ball to every subscriber of that match. Must not block. */
    void publish(BallView ball);

    /**
     * Publish a leaderboard update to every subscriber of that match. This is a
     * control message: it has no seq and bypasses the ball replay/dedupe path.
     */
    void publishLeaderboard(String matchId, List<LeaderboardEntry> leaderboard);

    /**
     * Publish one chat message to every subscriber of that match. Like the
     * leaderboard it has no seq and bypasses ball replay/dedupe.
     */
    void publishChat(String matchId, ChatMessageView message);

    /**
     * Publish one commentary line to every subscriber of that match. Like the
     * leaderboard it is a control message and bypasses ball replay/dedupe.
     */
    void publishCommentary(String matchId, int seq, String text);

    /**
     * Subscribe a client to a match.
     *
     * <p>since == null: live only, starting after the current latest seq.<br>
     * since >= 0: replay every ball with seq > since in order, then switch to live,
     * with no gaps and no duplicates.</p>
     */
    default Subscription subscribe(String matchId, Integer since, BallSink sink) {
        return subscribe(matchId, since, sink, null, null);
    }

    /**
     * Same as subscribe, and sends one leaderboard message before any replayed
     * ball when initialLeaderboard is not null. It bypasses seq tracking.
     */
    default Subscription subscribe(
            String matchId,
            Integer since,
            BallSink sink,
            List<LeaderboardEntry> initialLeaderboard) {
        return subscribe(matchId, since, sink, initialLeaderboard, null);
    }

    /**
     * Same as subscribe, and sends the initial leaderboard and the recent chat
     * history (oldest first) before any replayed ball. Both bypass seq tracking.
     */
    Subscription subscribe(
            String matchId,
            Integer since,
            BallSink sink,
            List<LeaderboardEntry> initialLeaderboard,
            List<ChatMessageView> initialChat);
}
