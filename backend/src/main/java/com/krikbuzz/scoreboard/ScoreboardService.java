package com.krikbuzz.scoreboard;

import com.krikbuzz.feed.Ball;
import java.util.List;

/**
 * Pure scoreboard computation from stored balls of one innings.
 */
public final class ScoreboardService {

    private ScoreboardService() {
    }

    /**
     * Builds the score for one innings from its balls. Total runs on a ball are
     * runs + extraRuns. Balls must belong to the innings given.
     */
    public static InningsScore score(int innings, List<Ball> inningsBalls) {
        InningsState state = new InningsState(innings);
        for (Ball ball : inningsBalls) {
            state.addDelivery(ball.getRuns() + ball.getExtraRuns(), ball.isWicket(), ball.isLegalBall());
        }
        return state.toScore();
    }
}
