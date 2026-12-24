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
 * <p>The open over is the next over that has not started:
 * - no balls yet: innings 1, over 0;
 * - last stored ball's innings is complete: next innings, over 0;
 * - otherwise: last stored ball's over + 1.
 *
 * <p>Any over that already has a stored ball is locked (409 if it is the most
 * recent over, 400 if it is an older over). Overs after the open over are too
 * far ahead (400).</p>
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
        OpenOver open = computeOpenOver(matchId);
        if (innings > open.innings()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is too far ahead");
        }
        if (innings < open.innings()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is in the past");
        }
        if (over > open.over()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is too far ahead");
        }
        if (over < open.over()) {
            if (open.innings() == open.lastInnings() && over == open.lastOver()) {
                throw new ApiException(HttpStatus.CONFLICT, "over is locked");
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is in the past");
        }
        if (!open.open()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over is too far ahead");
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
        Optional<Ball> lastOpt = balls.findTopByMatchIdOrderBySeqDesc(matchId);
        if (lastOpt.isEmpty()) {
            return new OpenOver(1, 0, true, 0, -1);
        }
        Ball last = lastOpt.get();
        int lastInnings = last.getInnings();
        int lastOver = last.getOverNumber();
        List<Ball> inningsBalls =
                balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, lastInnings);
        InningsState state = new InningsState(lastInnings);
        for (Ball ball : inningsBalls) {
            state.addDelivery(ball.getTotalRuns(), ball.isWicket(), ball.isLegalBall());
        }
        int innings;
        int over;
        if (state.complete()) {
            innings = lastInnings + 1;
            over = 0;
        } else {
            innings = lastInnings;
            over = lastOver + 1;
        }
        boolean open = over >= 0 && over <= MAX_OVER;
        return new OpenOver(innings, over, open, lastInnings, lastOver);
    }

    private void requireMatch(String matchId) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found");
        }
    }

    /** innings/over are the open over; lastInnings/lastOver are the last stored ball. */
    private record OpenOver(
            int innings, int over, boolean open, int lastInnings, int lastOver) {
    }
}
