package com.krikbuzz.prediction;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"id", "matchId", "innings", "over", "bucket", "points"})
public record PredictionView(
        Long id,
        String matchId,
        int innings,
        int over,
        String bucket,
        Integer points) {

    public static PredictionView from(Prediction prediction) {
        return new PredictionView(
                prediction.getId(),
                prediction.getMatchId(),
                prediction.getInnings(),
                prediction.getOverNumber(),
                prediction.getBucket(),
                prediction.getPoints());
    }
}
