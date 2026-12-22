package com.krikbuzz.sim;

import com.krikbuzz.feed.ExtraType;
import java.util.Random;

/**
 * Seeded random ball outcomes with a realistic cricket distribution:
 * dots 32%, 1s 29%, 2s 8%, 4s 12%, 6s 5%, wickets 5%, wides 3%, no-balls 2%,
 * byes 3%, leg-byes 1%.
 *
 * <p>Wides and no-balls add one extra run and are not legal balls. Byes and
 * leg-byes add one extra run and are legal balls. A wicket is always a legal
 * ball with no runs.</p>
 */
public class BallGenerator {

    private static final String[] WICKET_KINDS = {"bowled", "caught", "lbw", "run out", "stumped"};
    private static final int ONE = 32;
    private static final int TWO = 61;
    private static final int FOUR = 69;
    private static final int SIX = 81;
    private static final int WICKET = 86;
    private static final int WIDE = 91;
    private static final int NOBALL = 94;
    private static final int BYE = 96;
    private static final int LEGBYE = 99;

    private final Random random;

    public BallGenerator(long seed) {
        this.random = new Random(seed);
    }

    public Outcome next() {
        int roll = random.nextInt(100);
        if (roll < ONE) {
            return legal(0, false);
        }
        if (roll < TWO) {
            return legal(1, false);
        }
        if (roll < FOUR) {
            return legal(2, false);
        }
        if (roll < SIX) {
            return legal(4, false);
        }
        if (roll < WICKET) {
            return legal(6, false);
        }
        if (roll < WIDE) {
            String kind = WICKET_KINDS[random.nextInt(WICKET_KINDS.length)];
            return new Outcome(0, ExtraType.NONE, 0, true, kind, true);
        }
        if (roll < NOBALL) {
            return new Outcome(0, ExtraType.WIDE, 1, false, null, false);
        }
        if (roll < BYE) {
            return new Outcome(0, ExtraType.NOBALL, 1, false, null, false);
        }
        if (roll < LEGBYE) {
            return new Outcome(0, ExtraType.BYE, 1, false, null, true);
        }
        return new Outcome(0, ExtraType.LEGBYE, 1, false, null, true);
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
