package com.krikbuzz.scoreboard;

/**
 * Scoreboard for one innings. Serialized as JSON for scoreboard responses.
 */
public record InningsScore(
        int innings,
        int runs,
        int wickets,
        int legalBalls,
        String overs,
        double runRate,
        boolean complete) {
}
