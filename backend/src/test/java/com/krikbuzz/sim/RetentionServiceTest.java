package com.krikbuzz.sim;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.prediction.Prediction;
import com.krikbuzz.prediction.PredictionRepository;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc
class RetentionServiceTest {

    @Autowired
    RetentionService retentionService;

    @Autowired
    MatchRepository matchRepository;

    @Autowired
    BallRepository ballRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    UserRepository userRepository;

    @Autowired
    PredictionRepository predictionRepository;

    private String newMatch(String prefix) {
        String id = prefix + "-" + UUID.randomUUID();
        matchRepository.save(new Match(id, "Retention Match", "live"));
        return id;
    }

    private List<Ball> seedBalls(String matchId, int inningsCount, int ballsPerInnings) {
        List<Ball> balls = new ArrayList<>();
        int seq = 0;
        for (int innings = 1; innings <= inningsCount; innings++) {
            for (int b = 1; b <= ballsPerInnings; b++) {
                seq++;
                balls.add(new Ball(matchId, seq, innings, 0, b, "A. Batter", "B. Bowler",
                        0, ExtraType.NONE, 0, false, null, true));
            }
        }
        return ballRepository.saveAll(balls);
    }

    private void addCommentary(String matchId, int seq, String text) {
        jdbcTemplate.update(
                "insert into commentary (match_id, seq, text) values (?, ?, ?)",
                matchId, seq, text);
    }

    @Test
    void keepsOnlyLastThreeInningsOfBallsAndCommentary() {
        String id = newMatch("ret-five");
        // Innings 1..5 with 2 balls each: seq 1..10. Last 3 innings are 3, 4, 5 (seq 5..10).
        seedBalls(id, 5, 2);
        addCommentary(id, 1, "old first innings");
        addCommentary(id, 4, "old second innings");
        addCommentary(id, 5, "kept first ball of innings 3");
        addCommentary(id, 10, "kept last ball of innings 5");

        retentionService.prune();

        List<Ball> kept = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(id, 0);
        assertThat(kept).extracting(Ball::getSeq).containsExactly(5, 6, 7, 8, 9, 10);
        assertThat(kept).extracting(Ball::getInnings).containsOnly(3, 4, 5);
        // Seq never resets: max seq is still the last stored ball.
        assertThat(ballRepository.findMaxSeq(id)).isEqualTo(10);

        List<Integer> commentarySeqs = jdbcTemplate.queryForList(
                "select seq from commentary where match_id = ? order by seq", Integer.class, id);
        assertThat(commentarySeqs).containsExactly(5, 10);
    }

    @Test
    void deletesUnscoredPredictionsOfPrunedInningsButKeepsScoredOnesAndKeptInnings() {
        String id = newMatch("ret-pred");
        User fan = userRepository.save(new User(
                "ret-" + UUID.randomUUID() + "@test.local", "not-used", "Ret Fan", Role.FAN));
        // Innings 1..5 are seeded, so retention prunes innings 1 and 2.
        seedBalls(id, 5, 1);
        Prediction oldUnscored = predictionRepository.save(
                new Prediction(fan.getId(), id, 2, 0, "0-5"));
        Prediction oldScored = new Prediction(fan.getId(), id, 1, 0, "6-10");
        oldScored.setPoints(10);
        oldScored = predictionRepository.save(oldScored);
        Prediction keptUnscored = predictionRepository.save(
                new Prediction(fan.getId(), id, 3, 0, "11+"));

        retentionService.prune();

        List<Long> remaining = predictionRepository.findAll().stream()
                .filter(p -> p.getMatchId().equals(id))
                .map(Prediction::getId)
                .toList();
        assertThat(remaining).containsExactlyInAnyOrder(oldScored.getId(), keptUnscored.getId());
        assertThat(predictionRepository.findById(oldUnscored.getId())).isEmpty();
    }

    @Test
    void keepsOnlyLatestFiveHundredChatMessagesPerMatch() {
        String id = newMatch("ret-chat");
        User fan = userRepository.save(new User(
                "chat-" + UUID.randomUUID() + "@test.local", "not-used", "Chat Fan", Role.FAN));
        List<Object[]> rows = new ArrayList<>();
        for (int i = 1; i <= 505; i++) {
            rows.add(new Object[]{id, fan.getId(), "message " + i});
        }
        jdbcTemplate.batchUpdate(
                "insert into chat_messages (match_id, user_id, text) values (?, ?, ?)", rows);

        retentionService.prune();

        List<String> kept = jdbcTemplate.queryForList(
                "select text from chat_messages where match_id = ? order by id",
                String.class, id);
        assertThat(kept).hasSize(500);
        assertThat(kept.get(0)).isEqualTo("message 6");
        assertThat(kept.get(499)).isEqualTo("message 505");
    }

    @Test
    void keepsEverythingWhenMatchHasThreeOrFewerInnings() {
        String id = newMatch("ret-three");
        seedBalls(id, 3, 2);
        addCommentary(id, 1, "still kept");

        retentionService.prune();

        List<Ball> kept = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(id, 0);
        assertThat(kept).hasSize(6);
        assertThat(ballRepository.findMaxSeq(id)).isEqualTo(6);
        List<Integer> commentarySeqs = jdbcTemplate.queryForList(
                "select seq from commentary where match_id = ? order by seq", Integer.class, id);
        assertThat(commentarySeqs).containsExactly(1);
    }
}
