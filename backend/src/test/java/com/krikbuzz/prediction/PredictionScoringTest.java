package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.simulator.enabled=false")
class PredictionScoringTest {

    @Autowired
    PredictionRepository predictions;

    @Autowired
    PredictionScoringService scoring;

    @Autowired
    BallRepository balls;

    @Autowired
    MatchRepository matches;

    @Autowired
    UserRepository users;

    private String newMatch() {
        String id = "score-" + UUID.randomUUID();
        matches.save(new Match(id, "Scoring Test", "live"));
        return id;
    }

    private Long newUser(String name) {
        User user = users.save(new User(
                name.toLowerCase().replace(" ", "-") + "-" + UUID.randomUUID() + "@test.local",
                "not-used",
                name,
                Role.FAN));
        return user.getId();
    }

    private Prediction predict(Long userId, String matchId, int innings, int over, String bucket) {
        return predictions.save(new Prediction(userId, matchId, innings, over, bucket));
    }

    private static Ball ball(
            String matchId, int seq, int innings, int over, int ballInOver,
            int runs, ExtraType extraType, int extraRuns, boolean wicket, boolean legal) {
        return new Ball(matchId, seq, innings, over, ballInOver, "A. Batter", "B. Bowler",
                runs, extraType, extraRuns, wicket, wicket ? "bowled" : null, legal);
    }

    private Integer pointsOf(Long id) {
        return predictions.findById(id).orElseThrow().getPoints();
    }

    @Test
    void everyBucketPairScoresExactAdjacentOrZero() {
        assertThat(PredictionScoringService.pointsFor("0-5", "0-5")).isEqualTo(10);
        assertThat(PredictionScoringService.pointsFor("6-10", "6-10")).isEqualTo(10);
        assertThat(PredictionScoringService.pointsFor("11+", "11+")).isEqualTo(10);

        assertThat(PredictionScoringService.pointsFor("0-5", "6-10")).isEqualTo(3);
        assertThat(PredictionScoringService.pointsFor("6-10", "0-5")).isEqualTo(3);
        assertThat(PredictionScoringService.pointsFor("6-10", "11+")).isEqualTo(3);
        assertThat(PredictionScoringService.pointsFor("11+", "6-10")).isEqualTo(3);

        assertThat(PredictionScoringService.pointsFor("0-5", "11+")).isZero();
        assertThat(PredictionScoringService.pointsFor("11+", "0-5")).isZero();

        assertThat(PredictionScoringService.bucketFor(0)).isEqualTo("0-5");
        assertThat(PredictionScoringService.bucketFor(5)).isEqualTo("0-5");
        assertThat(PredictionScoringService.bucketFor(6)).isEqualTo("6-10");
        assertThat(PredictionScoringService.bucketFor(10)).isEqualTo("6-10");
        assertThat(PredictionScoringService.bucketFor(11)).isEqualTo("11+");
    }

    @Test
    void scoresAllBucketsAndCountsWidesAndNoBallsInOverTotal() {
        String id = newMatch();
        Long exact = newUser("Exact");
        Long adjacent = newUser("Adjacent");
        Long wrong = newUser("Wrong");
        Prediction pExact = predict(exact, id, 1, 0, "11+");
        Prediction pAdjacent = predict(adjacent, id, 1, 0, "6-10");
        Prediction pWrong = predict(wrong, id, 1, 0, "0-5");

        // Five legal dots, then a wide (4) and a no-ball (5 runs + 2 extra) = 11 runs.
        int seq = 1;
        for (int i = 1; i <= 5; i++) {
            balls.save(ball(id, seq++, 1, 0, i, 0, ExtraType.NONE, 0, false, true));
        }
        balls.save(ball(id, seq++, 1, 0, 6, 0, ExtraType.WIDE, 4, false, false));
        balls.save(ball(id, seq++, 1, 0, 6, 5, ExtraType.NOBALL, 2, false, false));

        // Only 5 legal balls: not complete, no scoring yet.
        assertThat(scoring.scoreCompletedOvers(id)).isZero();
        assertThat(pointsOf(pExact.getId())).isNull();

        // Sixth legal ball completes the over. Total 11 -> bucket 11+.
        balls.save(ball(id, seq, 1, 0, 6, 0, ExtraType.NONE, 0, false, true));
        assertThat(scoring.scoreCompletedOvers(id)).isEqualTo(3);

        assertThat(pointsOf(pExact.getId())).isEqualTo(10);
        assertThat(pointsOf(pAdjacent.getId())).isEqualTo(3);
        assertThat(pointsOf(pWrong.getId())).isZero();
    }

    @Test
    void predictionIsScoredExactlyOnceWhenScorerRunsTwice() {
        String id = newMatch();
        Long fan = newUser("Once");
        Prediction prediction = predict(fan, id, 1, 0, "0-5");
        for (int i = 1; i <= 6; i++) {
            balls.save(ball(id, i, 1, 0, i, 1, ExtraType.NONE, 0, false, true));
        }

        assertThat(scoring.scoreCompletedOvers(id)).isEqualTo(1);
        assertThat(pointsOf(prediction.getId())).isEqualTo(3);

        assertThat(scoring.scoreCompletedOvers(id)).isZero();
        assertThat(pointsOf(prediction.getId())).isEqualTo(3);
    }

    @Test
    void overCutShortByTenthWicketAlsoScores() {
        String id = newMatch();
        Long fan = newUser("All Out");
        Prediction prediction = predict(fan, id, 1, 1, "0-5");
        int seq = 1;
        // Over 0: 6 legal wicket balls (6 wickets).
        for (int i = 1; i <= 6; i++) {
            balls.save(ball(id, seq++, 1, 0, i, 0, ExtraType.NONE, 0, true, true));
        }
        // Over 1: 3 wicket balls (9 wickets), then the 10th wicket on the 4th ball.
        for (int i = 1; i <= 4; i++) {
            balls.save(ball(id, seq++, 1, 1, i, 0, ExtraType.NONE, 0, true, true));
        }

        assertThat(scoring.scoreCompletedOvers(id)).isEqualTo(1);
        assertThat(pointsOf(prediction.getId())).isEqualTo(10);
        assertThat(scoring.scoreCompletedOvers(id)).isZero();
    }

    @Test
    void pendingPredictionForOverNotStartedStaysUnscored() {
        String id = newMatch();
        Long fan = newUser("Waiting");
        Prediction prediction = predict(fan, id, 1, 1, "0-5");
        // Only over 0 exists (and is not even complete).
        balls.save(ball(id, 1, 1, 0, 1, 1, ExtraType.NONE, 0, false, true));
        assertThat(scoring.scoreCompletedOvers(id)).isZero();
        assertThat(pointsOf(prediction.getId())).isNull();

        // Complete over 0: over 1 still has no balls, so it stays unscored.
        for (int i = 2; i <= 6; i++) {
            balls.save(ball(id, i, 1, 0, i, 1, ExtraType.NONE, 0, false, true));
        }
        assertThat(scoring.scoreCompletedOvers(id)).isZero();
        assertThat(pointsOf(prediction.getId())).isNull();
    }
}
