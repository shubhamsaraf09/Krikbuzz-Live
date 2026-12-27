package com.krikbuzz.prediction;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.scoreboard.InningsState;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import com.krikbuzz.web.ApiException;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prediction submission and the "open over" rule.
 *
 * <p>The current innings is the innings of the last stored ball, or the next
 * innings when the last stored innings is complete (10 wickets or 20 overs);
 * with no balls it is innings 1. In that innings the last started over is the
 * highest over_number stored so far, or -1 when no over has started yet.
 *
 * <p>A fan may predict ANY over in the current innings that has not started
 * (over > last started over, up to 19). Started or completed overs and earlier
 * innings are locked (409 "over is locked"). An invalid bucket, an over above
 * 19 or a later innings returns 400. The DB unique constraint returns 409 for a
 * duplicate prediction.
 *
 * <p>The open over for /predictions/open is still the next over that has not
 * started: no balls -> innings 1 over 0; complete innings -> next innings over
 * 0; otherwise last started over + 1.</p>
 */
@Service
public class PredictionService {

    public static final int MAX_OVER = 19;

    private final PredictionRepository predictions;
    private final BallRepository balls;
    private final MatchRepository matches;
    private final UserRepository users;

    public PredictionService(
            PredictionRepository predictions,
            BallRepository balls,
            MatchRepository matches,
            UserRepository users) {
        this.predictions = predictions;
        this.balls = balls;
        this.matches = matches;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public OpenOverView openOver(String matchId) {
        requireMatch(matchId);
        OpenOver open = computeOpenOver(matchId);
        return new OpenOverView(open.innings(), open.over(), open.open());
    }

    @Transactional
    public PredictionView predict(String matchId, String email, PredictionRequest request) {
        if (request == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid request body");
        }
        String bucket = request.bucket();
        if (bucket == null || !PredictionScoringService.BUCKETS.contains(bucket)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "bucket must be one of 0-5, 6-10, 11+");
        }
        if (request.innings() == null || request.innings() < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "innings must be 1 or more");
        }
        if (request.over() == null || request.over() < 0 || request.over() > MAX_OVER) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over must be between 0 and 19");
        }
        requireMatch(matchId);

        int innings = request.innings();
        int over = request.over();
        CurrentOver current = currentOver(matchId);
        if (innings < current.innings()) {
            throw new ApiException(HttpStatus.CONFLICT, "over is locked");
        }
        if (innings > current.innings()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is too far ahead");
        }
        if (over <= current.lastStartedOver()) {
            throw new ApiException(HttpStatus.CONFLICT, "over is locked");
        }

        User user = users.findByEmail(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized"));
        Prediction prediction = new Prediction(user.getId(), matchId, innings, over, bucket);
        try {
            prediction = predictions.saveAndFlush(prediction);
        } catch (DataIntegrityViolationException ex) {
            // DB UNIQUE (user_id, match_id, innings, over_number) decides races.
            throw new ApiException(HttpStatus.CONFLICT, "already predicted");
        }
        return PredictionView.from(prediction);
    }

    @Transactional(readOnly = true)
    public List<PredictionView> mine(String matchId, String email) {
        requireMatch(matchId);
        User user = users.findByEmail(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized"));
        return predictions
                .findByMatchIdAndUserIdOrderByInningsAscOverNumberAsc(matchId, user.getId())
                .stream()
                .map(PredictionView::from)
                .toList();
    }

    private OpenOver computeOpenOver(String matchId) {
        CurrentOver current = currentOver(matchId);
        int nextOver = current.lastStartedOver() + 1;
        boolean open = nextOver >= 0 && nextOver <= MAX_OVER;
        return new OpenOver(current.innings(), nextOver, open);
    }

    /**
     * Current innings and the last over that has started in it (-1 when no over
     * has started yet in that innings).
     */
    private CurrentOver currentOver(String matchId) {
        Optional<Ball> lastOpt = balls.findTopByMatchIdOrderBySeqDesc(matchId);
        if (lastOpt.isEmpty()) {
            return new CurrentOver(1, -1);
        }
        int innings = lastOpt.get().getInnings();
        List<Ball> inningsBalls =
                balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        InningsState state = new InningsState(innings);
        int lastStartedOver = -1;
        for (Ball ball : inningsBalls) {
            state.addDelivery(ball.getTotalRuns(), ball.isWicket(), ball.isLegalBall());
            lastStartedOver = Math.max(lastStartedOver, ball.getOverNumber());
        }
        if (state.complete()) {
            return new CurrentOver(innings + 1, -1);
        }
        return new CurrentOver(innings, lastStartedOver);
    }

    private void requireMatch(String matchId) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found");
        }
    }

    /** innings/over are the next open over, or the first over after a finished innings. */
    private record OpenOver(int innings, int over, boolean open) {
    }

    /** Current innings and its last started over, or -1 when none has started. */
    private record CurrentOver(int innings, int lastStartedOver) {
    }
}
