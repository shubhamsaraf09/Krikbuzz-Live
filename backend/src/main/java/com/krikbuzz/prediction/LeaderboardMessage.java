package com.krikbuzz.prediction;

import java.util.List;

/**
 * WebSocket message for leaderboard updates. It has NO seq field and never
 * goes through the ball replay/dedupe path.
 */
public record LeaderboardMessage(String type, List<LeaderboardEntry> leaderboard) {

    public static final String TYPE_LEADERBOARD = "leaderboard";

    public static LeaderboardMessage of(List<LeaderboardEntry> entries) {
        return new LeaderboardMessage(TYPE_LEADERBOARD, entries);
    }
}
