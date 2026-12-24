package com.krikbuzz.ws;

import com.krikbuzz.commentary.CommentaryService;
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
    private final CommentaryService commentaryService;

    public MatchHubBallPublisher(
            MatchHub matchHub,
            PredictionScoringService scoring,
            LeaderboardService leaderboardService,
            CommentaryService commentaryService) {
        this.matchHub = matchHub;
        this.scoring = scoring;
        this.leaderboardService = leaderboardService;
        this.commentaryService = commentaryService;
    }

    @Override
    public void publish(BallView ball) {
        matchHub.publish(ball);
        // Async hand-off: only offers the ball to a bounded queue. A failure here
        // must never affect the ball broadcast or scoring.
        try {
            commentaryService.onBall(ball);
        } catch (RuntimeException ex) {
            // onBall already swallows its own errors; this is belt and suspenders.
        }
        int scored = scoring.scoreCompletedOvers(ball.matchId());
        if (scored > 0) {
            matchHub.publishLeaderboard(
                    ball.matchId(),
                    leaderboardService.leaderboard(
                            ball.matchId(), LeaderboardService.WS_TOP));
        }
    }
}
