package com.krikbuzz.ws;

import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.prediction.PredictionScoringService;
import org.springframework.stereotype.Component;

/** Forwards every stored ball to the WebSocket hub and scores completed overs. */
@Component
public class MatchHubBallPublisher implements BallPublisher {

    private final MatchHub matchHub;
    private final PredictionScoringService scoring;

    public MatchHubBallPublisher(
            MatchHub matchHub, PredictionScoringService scoring) {
        this.matchHub = matchHub;
        this.scoring = scoring;
    }

    @Override
    public void publish(BallView ball) {
        matchHub.publish(ball);
        scoring.scoreCompletedOvers(ball.matchId());
    }
}
