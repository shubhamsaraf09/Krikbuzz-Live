package com.krikbuzz.prediction;

/** Body of POST /api/matches/{id}/predictions. Boxed fields so missing values give 400. */
public record PredictionRequest(Integer innings, Integer over, String bucket) {
}
