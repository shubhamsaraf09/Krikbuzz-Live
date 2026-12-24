package com.krikbuzz.prediction;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps scoring safe across restarts: at startup and every minute, scores any
 * unscored predictions whose over is already complete.
 */
@Component
public class PredictionSweep {

    private final PredictionRepository predictions;
    private final PredictionScoringService scoring;

    public PredictionSweep(
            PredictionRepository predictions,
            PredictionScoringService scoring) {
        this.predictions = predictions;
        this.scoring = scoring;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        sweepAll();
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 60_000L)
    public void scheduledSweep() {
        sweepAll();
    }

    public void sweepAll() {
        for (String matchId : predictions.findMatchIdsWithUnscored()) {
            scoring.scoreCompletedOvers(matchId);
        }
    }
}
