package com.krikbuzz.prediction;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scores predictions for completed overs.
 *
 * <p>An over is complete when 6 legal balls are stored in it, or when the 10th
 * wicket of the innings falls in it. Its total is runs + extraRuns of ALL
 * deliveries with that over number (wides and no-balls included). Points are
 * written with a conditional UPDATE (points IS NULL), so scoring is idempotent
 * and safe to run more than once.</p>
 */
@Service
public class PredictionScoringService {

    public static final String BUCKET_LOW = "0-5";
    public static final String BUCKET_MID = "6-10";
    public static final String BUCKET_HIGH = "11+";
    public static final Set<String> BUCKETS =
            Set.of(BUCKET_LOW, BUCKET_MID, BUCKET_HIGH);

    public static final int POINTS_EXACT = 10;
    public static final int POINTS_ADJACENT = 3;

    private final PredictionRepository predictions;
    private final BallRepository balls;

    public PredictionScoringService(PredictionRepository predictions, BallRepository balls) {
        this.predictions = predictions;
        this.balls = balls;
    }

    /**
     * Scores every unscored prediction of a match whose over is complete.
     *
     * @return number of predictions that got points in this run
     */
    @Transactional
    public int scoreCompletedOvers(String matchId) {
        List<Prediction> unscored = predictions.findByMatchIdAndPointsIsNull(matchId);
        if (unscored.isEmpty()) {
            return 0;
        }
        // Group by (innings, over) so each over is computed once.
        Map<Long, List<Prediction>> groups = new LinkedHashMap<>();
        for (Prediction prediction : unscored) {
            long key = ((long) prediction.getInnings() << 16)
                    | (prediction.getOverNumber() & 0xFFFFL);
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(prediction);
        }
        int updated = 0;
        for (List<Prediction> group : groups.values()) {
            Prediction first = group.get(0);
            Optional<String> actual = completedOverBucket(
                    matchId, first.getInnings(), first.getOverNumber());
            if (actual.isEmpty()) {
                continue;
            }
            Set<String> predictedBuckets = new LinkedHashSet<>();
            for (Prediction prediction : group) {
                predictedBuckets.add(prediction.getBucket());
            }
            for (String predicted : predictedBuckets) {
                int points = pointsFor(predicted, actual.get());
                updated += predictions.scoreBucket(
                        matchId,
                        first.getInnings(),
                        first.getOverNumber(),
                        predicted,
                        points);
            }
        }
        return updated;
    }

    /** Bucket for a completed over, or empty when the over is not complete or has no balls. */
    private Optional<String> completedOverBucket(String matchId, int innings, int overNumber) {
        List<Ball> inningsBalls =
                balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        int legalInOver = 0;
        int totalRuns = 0;
        int wicketsUpToOver = 0;
        boolean hasBall = false;
        for (Ball ball : inningsBalls) {
            if (ball.getOverNumber() < overNumber) {
                if (ball.isWicket()) {
                    wicketsUpToOver++;
                }
            } else if (ball.getOverNumber() == overNumber) {
                hasBall = true;
                totalRuns += ball.getRuns() + ball.getExtraRuns();
                if (ball.isLegalBall()) {
                    legalInOver++;
                }
                if (ball.isWicket()) {
                    wicketsUpToOver++;
                }
            } else {
                break;
            }
        }
        if (!hasBall) {
            return Optional.empty();
        }
        boolean complete = legalInOver >= 6 || wicketsUpToOver >= 10;
        if (!complete) {
            return Optional.empty();
        }
        return Optional.of(bucketFor(totalRuns));
    }

    public static String bucketFor(int overRuns) {
        if (overRuns <= 5) {
            return BUCKET_LOW;
        }
        if (overRuns <= 10) {
            return BUCKET_MID;
        }
        return BUCKET_HIGH;
    }

    public static int pointsFor(String predicted, String actual) {
        if (predicted.equals(actual)) {
            return POINTS_EXACT;
        }
        if (areAdjacent(predicted, actual)) {
            return POINTS_ADJACENT;
        }
        return 0;
    }

    private static boolean areAdjacent(String a, String b) {
        return (BUCKET_LOW.equals(a) && BUCKET_MID.equals(b))
                || (BUCKET_MID.equals(a) && BUCKET_LOW.equals(b))
                || (BUCKET_MID.equals(a) && BUCKET_HIGH.equals(b))
                || (BUCKET_HIGH.equals(a) && BUCKET_MID.equals(b));
    }
}
