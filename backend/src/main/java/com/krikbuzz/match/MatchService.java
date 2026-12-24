package com.krikbuzz.match;

import com.krikbuzz.commentary.CommentaryRepository;
import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.scoreboard.InningsScore;
import com.krikbuzz.scoreboard.InningsState;
import com.krikbuzz.scoreboard.ScoreboardService;
import com.krikbuzz.web.ApiException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of matches: match list, ball feed and current scoreboard.
 */
@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final CommentaryRepository commentaryRepository;

    public MatchService(
            MatchRepository matchRepository,
            BallRepository ballRepository,
            CommentaryRepository commentaryRepository) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.commentaryRepository = commentaryRepository;
    }

    @Transactional(readOnly = true)
    public List<MatchView> listMatches() {
        Sort sort = Sort.by("createdAt").ascending().and(Sort.by("id").ascending());
        return matchRepository.findAll(sort).stream().map(this::toView).toList();
    }

    @Transactional(readOnly = true)
    public MatchView getMatchView(String matchId) {
        return toView(requireMatch(matchId));
    }

    /**
     * Balls with seq > since, ascending. For since <= 0 only the latest 1000 balls
     * are returned, so a full replay stays small after retention deletes old rows.
     */
    @Transactional(readOnly = true)
    public List<BallView> getBallsSince(String matchId, int since) {
        requireMatch(matchId);
        int after = Math.max(since, 0);
        Map<Integer, String> commentary = commentaryRepository.findByMatchId(matchId);
        if (after == 0) {
            List<Ball> latest = new ArrayList<>(
                    ballRepository.findTop1000ByMatchIdOrderBySeqDesc(matchId));
            Collections.reverse(latest);
            return latest.stream()
                    .map(ball -> BallView.from(ball, commentary.get(ball.getSeq())))
                    .toList();
        }
        return ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, after)
                .stream()
                .map(ball -> BallView.from(ball, commentary.get(ball.getSeq())))
                .toList();
    }

    /** Current latest seq for a match, or 0 when the match has no balls. */
    @Transactional(readOnly = true)
    public int latestSeq(String matchId) {
        requireMatch(matchId);
        return ballRepository.findMaxSeq(matchId);
    }

    private Match requireMatch(String matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Match not found"));
    }

    private MatchView toView(Match match) {
        InningsScore scoreboard = currentScore(match.getId());
        return new MatchView(match.getId(), match.getTitle(), match.getStatus(), scoreboard);
    }

    private InningsScore currentScore(String matchId) {
        Optional<Ball> lastBall = ballRepository.findTopByMatchIdOrderBySeqDesc(matchId);
        if (lastBall.isEmpty()) {
            return new InningsState(1).toScore();
        }
        int innings = lastBall.get().getInnings();
        List<Ball> inningsBalls =
                ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        return ScoreboardService.score(innings, inningsBalls);
    }
}
