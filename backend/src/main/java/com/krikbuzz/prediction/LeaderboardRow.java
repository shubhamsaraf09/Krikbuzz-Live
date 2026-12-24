package com.krikbuzz.prediction;

/** Aggregated scored predictions for one fan, before ranking. */
public record LeaderboardRow(
        Long userId,
        String name,
        Long points,
        Long predictions,
        Long correct) {
}
