package com.krikbuzz.ws;

import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.prediction.LeaderboardService;
import com.krikbuzz.prediction.PredictionScoringService;
import org.springframework.stereotype.Component;

/** Forwards every stored ball, scores completed overs and pushes leaderboard updates. */
@Component
public class MatchHubBallPublisher implements BallPublisher {

    private final MatchHub matchHub;
    private final PredictionScoringService scoring;
    private final LeaderboardService leaderboardService;

    public MatchHubBallPublisher(
            MatchHub matchHub,
            PredictionScoringService scoring,
            LeaderboardService leaderboardService) {
        this.matchHub = matchHub;
        this.scoring = scoring;
        this.leaderboardService = leaderboardService;
    }

    @Override
    public void publish(BallView ball) {
        matchHub.publish(ball);
        int scored = scoring.scoreCompletedOvers(ball.matchId());
        if (scored > 0) {
            matchHub.publishLeaderboard(
                    ball.matchId(),
                    leaderboardService.leaderboard(
                            ball.matchId(), LeaderboardService.WS_TOP));
        }
    }
}
