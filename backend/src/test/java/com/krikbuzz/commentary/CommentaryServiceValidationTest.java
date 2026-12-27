package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;
import java.time.Clock;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CommentaryServiceValidationTest {

    private CommentaryService service;

    private static BallView ball(int runs, ExtraType extra, int extraRuns,
            boolean wicket, String wicketKind) {
        return new BallView("ball", 1, "m", 1, 3, 3, "A. Batter", "B. Bowler",
                runs, extra, extraRuns, wicket, wicketKind, extra != ExtraType.WIDE
                        && extra != ExtraType.NOBALL, null);
    }

    private static BallView dot() {
        return ball(0, ExtraType.NONE, 0, false, null);
    }

    private static BallView single() {
        return ball(1, ExtraType.NONE, 0, false, null);
    }

    private static BallView two() {
        return ball(2, ExtraType.NONE, 0, false, null);
    }

    private static BallView four() {
        return ball(4, ExtraType.NONE, 0, false, null);
    }

    private static BallView six() {
        return ball(6, ExtraType.NONE, 0, false, null);
    }

    private static BallView wicket() {
        return ball(0, ExtraType.NONE, 0, true, "bowled");
    }

    private static BallView wide() {
        return ball(0, ExtraType.WIDE, 1, false, null);
    }

    private static BallView noBall() {
        return ball(0, ExtraType.NOBALL, 1, false, null);
    }

    private static BallView bye() {
        return ball(0, ExtraType.BYE, 1, false, null);
    }

    private static BallView legBye() {
        return ball(0, ExtraType.LEGBYE, 1, false, null);
    }

    @BeforeEach
    void setUp() {
        service = new CommentaryService(null, new CommentaryProperties(), null, null, null,
                new ObjectMapper(), Clock.systemUTC());
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
    }

    static Stream<Arguments> rejectedCases() {
        return Stream.of(
                // Regression: dot ball with a wicket claim, names and ordinals.
                Arguments.of("Pandya is out to Jadeja on the third ball of the third over, no runs.",
                        dot()),
                // Wicket words on a non-wicket ball.
                Arguments.of("A. Batter is out.", dot()),
                Arguments.of("A. Batter is bowled.", dot()),
                Arguments.of("A. Batter is caught.", dot()),
                Arguments.of("A. Batter is lbw.", dot()),
                Arguments.of("A. Batter is stumped.", dot()),
                Arguments.of("A. Batter takes a wicket.", dot()),
                Arguments.of("A. Batter is dismissed.", dot()),
                Arguments.of("A dismissal for A. Batter.", dot()),
                Arguments.of("A. Batter departs.", dot()),
                Arguments.of("A. Batter is gone.", dot()),
                Arguments.of("A. Batter is run out.", dot()),
                // Four words when runs are not 4.
                Arguments.of("A. Batter hits four.", dot()),
                Arguments.of("A. Batter hits fours.", single()),
                Arguments.of("A. Batter finds the boundary.", dot()),
                // Six words when runs are not 6.
                Arguments.of("A. Batter hits six.", dot()),
                Arguments.of("A. Batter hits sixes.", dot()),
                Arguments.of("A. Batter hits a maximum.", four()),
                // Extra words when the extra type is different.
                Arguments.of("B. Bowler bowls a wide.", dot()),
                Arguments.of("B. Bowler bowls a no ball.", dot()),
                Arguments.of("B. Bowler bowls a no-ball.", dot()),
                Arguments.of("A. Batter runs a bye.", dot()),
                Arguments.of("A. Batter runs a leg bye.", dot()),
                // Wicket ball that does not mention the dismissal or the batter.
                Arguments.of("B. Bowler strikes.", wicket()),
                // Ordinal and number words that do not match the runs.
                Arguments.of("A. Batter is beaten on the third ball.", dot()),
                Arguments.of("A. Batter is beaten on the first ball.", dot()),
                Arguments.of("A. Batter is beaten on the second ball.", dot()),
                Arguments.of("A. Batter takes one.", dot()),
                Arguments.of("A. Batter takes two.", single()),
                Arguments.of("A. Batter scores ten.", four()),
                // Single only when runs is 1.
                Arguments.of("A. Batter takes a single.", dot()),
                Arguments.of("A. Batter takes a single.", two()),
                // Dot or no run only when runs is 0 and not a wicket.
                Arguments.of("A. Batter takes a dot ball.", single()),
                Arguments.of("A. Batter plays no run.", single()),
                Arguments.of("A. Batter plays a dot ball.", wicket()),
                // Capitalised name token that is not the batter or bowler.
                Arguments.of("A. Batter drives to Pandya.", four()),
                Arguments.of("A. Batter drives to Jadeja.", four()),
                Arguments.of("Virat Kohli drives.", four()),
                // Over talk is never allowed.
                Arguments.of("A. Batter drives for four this over.", four()),
                Arguments.of("A. Batter drives for four in the over.", four()),
                // Existing checks: length, newline and unknown numbers.
                Arguments.of("A. Batter " + "a".repeat(160), four()),
                Arguments.of("A. Batter\n drives for four.", four()),
                Arguments.of("A. Batter takes 99 runs.", four()));
    }

    static Stream<Arguments> acceptedCases() {
        return Stream.of(
                Arguments.of("B. Bowler sends down a dot ball to A. Batter.", dot()),
                Arguments.of("A. Batter defends it, no run.", dot()),
                Arguments.of("A. Batter takes a single off B. Bowler.", single()),
                Arguments.of("A. Batter takes two off B. Bowler.", two()),
                Arguments.of("A. Batter takes 3 off B. Bowler.",
                        ball(3, ExtraType.NONE, 0, false, null)),
                Arguments.of("A. Batter drives B. Bowler for four.", four()),
                Arguments.of("A. Batter smashes B. Bowler for six.", six()),
                Arguments.of("A. Batter is bowled by B. Bowler.", wicket()),
                Arguments.of("A. Batter is out to B. Bowler.", wicket()),
                Arguments.of("B. Bowler strays down leg, wide called.", wide()),
                Arguments.of("B. Bowler oversteps, no-ball called.", noBall()),
                Arguments.of("A. Batter takes a bye off B. Bowler.", bye()),
                Arguments.of("A. Batter adds a leg bye off B. Bowler.", legBye()));
    }

    @ParameterizedTest
    @MethodSource("rejectedCases")
    void rejectsUngroundedLine(String line, BallView ball) {
        assertThat(service.validate(line, ball)).isNull();
    }

    @ParameterizedTest
    @MethodSource("acceptedCases")
    void acceptsGroundedLine(String line, BallView ball) {
        assertThat(service.validate(line, ball)).isEqualTo(line);
    }

    @Test
    void promptSendsOverBallInCricketNotation() {
        String prompt = service.prompt(ball(0, ExtraType.NONE, 0, false, null));
        assertThat(prompt).contains("\"overBall\":\"3.3\"");
        assertThat(prompt).doesNotContain("ballInOver");
        assertThat(prompt).doesNotContain("\"over\":");
    }
}
