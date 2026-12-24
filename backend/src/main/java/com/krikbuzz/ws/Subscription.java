package com.krikbuzz.ws;

import com.krikbuzz.prediction.LeaderboardEntry;
import java.util.List;

/** Handle to one hub subscription. Close it to stop delivery and unregister. */
public interface Subscription {

    /** Sends one leaderboard message to this subscriber only (not seq-tracked). */
    void sendLeaderboard(List<LeaderboardEntry> leaderboard);

    void close();
}
