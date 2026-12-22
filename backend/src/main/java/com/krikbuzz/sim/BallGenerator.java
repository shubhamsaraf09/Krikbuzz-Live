package com.krikbuzz.sim;

import com.krikbuzz.feed.ExtraType;
import java.util.Random;

/**
 * Seeded random ball outcomes with a realistic cricket distribution:
 * dots 35%, 1s 30%, 2s 8%, 4s 12%, 6s 5%, wickets 5%, wides 3%, no-balls 2%.
 *
 * <p>Wides and no-balls add one extra run and are not legal balls. A wicket is
 * always a legal ball with no runs.</p>
 */
public class BallGenerator {

    private static final String[] WICKET_KINDS = {"bowled", "caught", "lbw", "run out", "stumped"};
    private static final int WIDE = 95;
    private static final int NOBALL = 98;

    private final Random random;

    public BallGenerator(long seed) {
        this.random = new Random(seed);
    }

    public Outcome next() {
        int roll = random.nextInt(100);
        if (roll < 35) {
            return legal(0, false);
        }
        if (roll < 65) {
            return legal(1, false);
        }
        if (roll < 73) {
            return legal(2, false);
        }
        if (roll < 85) {
            return legal(4, false);
        }
        if (roll < 90) {
            return legal(6, false);
        }
        if (roll < WIDE) {
            String kind = WICKET_KINDS[random.nextInt(WICKET_KINDS.length)];
            return new Outcome(0, ExtraType.NONE, 0, true, kind, true);
        }
        if (roll < NOBALL) {
            return new Outcome(0, ExtraType.WIDE, 1, false, null, false);
        }
        return new Outcome(0, ExtraType.NOBALL, 1, false, null, false);
    }

    private static Outcome legal(int runs, boolean wicket) {
        return new Outcome(runs, ExtraType.NONE, 0, wicket, null, true);
    }

    /**
     * One delivery. Total runs = runs + extraRuns.
     */
    public record Outcome(
            int runs,
            ExtraType extraType,
            int extraRuns,
            boolean wicket,
            String wicketKind,
            boolean legalBall) {

        public int totalRuns() {
            return runs + extraRuns;
        }
    }
}
