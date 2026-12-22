package com.krikbuzz.match;

import com.krikbuzz.scoreboard.InningsScore;

/**
 * A match with the scoreboard of its current innings.
 */
public record MatchView(
        String id,
        String title,
        String status,
        InningsScore scoreboard) {
}
