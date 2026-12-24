package com.krikbuzz.prediction;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"rank", "userId", "name", "points", "predictions", "correct"})
public record LeaderboardEntry(
        int rank,
        Long userId,
        String name,
        long points,
        long predictions,
        long correct) {
}
