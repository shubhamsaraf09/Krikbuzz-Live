package com.krikbuzz.scoreboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.ExtraType;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScoreboardServiceTest {

    private static int seq = 0;

    private static Ball ball(
            int innings, int runs, ExtraType extraType, int extraRuns, boolean wicket, boolean legalBall) {
        return new Ball("match", ++seq, innings, 0, 1, "A. Batter", "B. Bowler",
                runs, extraType, extraRuns, wicket, wicket ? "bowled" : null, legalBall);
    }

    @Test
    void extrasAddRunsAndByesAndLegByesAreLegalWhileWideAndNoBallAreNot() {
        List<Ball> balls = List.of(
                ball(1, 0, ExtraType.NONE, 0, false, true),   // dot
                ball(1, 4, ExtraType.NONE, 0, false, true),   // four
                ball(1, 0, ExtraType.BYE, 2, false, true),    // bye: legal, +2
                ball(1, 0, ExtraType.LEGBYE, 1, false, true), // leg-bye: legal, +1
                ball(1, 0, ExtraType.WIDE, 1, false, false),  // wide: not legal, +1
                ball(1, 1, ExtraType.NOBALL, 1, false, false)); // no-ball: not legal, +2

        InningsScore score = ScoreboardService.score(1, balls);

        assertThat(score.runs()).isEqualTo(10); // 4 + 2 + 1 + 1 + 2
        assertThat(score.wickets()).isZero();
        assertThat(score.legalBalls()).isEqualTo(4); // dot, four, bye, leg-bye
        assertThat(score.overs()).isEqualTo("0.4");
        assertThat(score.runRate()).isEqualTo(15.0); // 10 runs / (4/6) overs
        assertThat(score.complete()).isFalse();
    }

    @Test
    void sixLegalBallsWithOneWicketMakeOneOver() {
        List<Ball> balls = List.of(
                ball(1, 1, ExtraType.NONE, 0, false, true),
                ball(1, 0, ExtraType.NONE, 0, true, true),
                ball(1, 2, ExtraType.NONE, 0, false, true),
                ball(1, 0, ExtraType.NONE, 0, false, true),
                ball(1, 4, ExtraType.NONE, 0, false, true),
                ball(1, 0, ExtraType.NONE, 0, false, true),
                ball(1, 0, ExtraType.WIDE, 1, false, false)); // after the over: 1.0 still

        InningsScore score = ScoreboardService.score(1, balls);

        assertThat(score.innings()).isEqualTo(1);
        assertThat(score.runs()).isEqualTo(8);
        assertThat(score.wickets()).isEqualTo(1);
        assertThat(score.legalBalls()).isEqualTo(6);
        assertThat(score.overs()).isEqualTo("1.0");
        assertThat(score.runRate()).isEqualTo(8.0);
        assertThat(score.complete()).isFalse();
    }

    @Test
    void emptyInningsHasZeroScoreAndZeroRunRate() {
        InningsScore score = ScoreboardService.score(3, List.of());

        assertThat(score.innings()).isEqualTo(3);
        assertThat(score.runs()).isZero();
        assertThat(score.wickets()).isZero();
        assertThat(score.legalBalls()).isZero();
        assertThat(score.overs()).isEqualTo("0.0");
        assertThat(score.runRate()).isZero();
        assertThat(score.complete()).isFalse();
    }

    @Test
    void scoreIsCompleteAtTenWickets() {
        List<Ball> balls = java.util.stream.IntStream.range(0, 10)
                .mapToObj(i -> ball(1, 0, ExtraType.NONE, 0, true, true))
                .toList();

        InningsScore score = ScoreboardService.score(1, balls);

        assertThat(score.wickets()).isEqualTo(10);
        assertThat(score.legalBalls()).isEqualTo(10);
        assertThat(score.overs()).isEqualTo("1.4");
        assertThat(score.complete()).isTrue();
    }
}
