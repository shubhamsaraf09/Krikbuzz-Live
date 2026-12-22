package com.krikbuzz.scoreboard;

/**
 * Pure cricket innings arithmetic. No Spring or database dependencies.
 *
 * <p>A delivery is described by total runs (runs + extra runs), whether it took a
 * wicket and whether it was a legal ball. Wides and no-balls are not legal balls,
 * so they add runs but do not advance the over. Byes and leg-byes are legal.</p>
 */
public final class InningsState {

    public static final int BALLS_PER_OVER = 6;
    public static final int MAX_OVERS = 20;
    public static final int MAX_WICKETS = 10;
    public static final int MAX_LEGAL_BALLS = MAX_OVERS * BALLS_PER_OVER;

    private final int innings;
    private int runs;
    private int wickets;
    private int legalBalls;

    public InningsState(int innings) {
        this.innings = innings;
    }

    public void addDelivery(int totalRuns, boolean wicket, boolean legalBall) {
        if (totalRuns < 0) {
            throw new IllegalArgumentException("totalRuns must not be negative");
        }
        runs += totalRuns;
        if (wicket) {
            wickets++;
        }
        if (legalBall) {
            legalBalls++;
        }
    }

    public int innings() {
        return innings;
    }

    public int runs() {
        return runs;
    }

    public int wickets() {
        return wickets;
    }

    public int legalBalls() {
        return legalBalls;
    }

    /** 0-based number of the current over (completed overs). */
    public int over() {
        return legalBalls / BALLS_PER_OVER;
    }

    /** 1-based slot in the current over for the next delivery. */
    public int ballInOver() {
        return (legalBalls % BALLS_PER_OVER) + 1;
    }

    /** True after 10 wickets or 20 overs (120 legal balls). */
    public boolean complete() {
        return wickets >= MAX_WICKETS || legalBalls >= MAX_LEGAL_BALLS;
    }

    /** Overs display such as "0.0", "0.5", "1.0", "4.3". Never "4.6". */
    public String overs() {
        return formatOvers(legalBalls);
    }

    /** Runs per over: runs / (legal balls / 6), 0 when there are no legal balls. */
    public double runRate() {
        return runRate(runs, legalBalls);
    }

    public InningsScore toScore() {
        return new InningsScore(innings, runs, wickets, legalBalls, overs(), runRate(), complete());
    }

    public static String formatOvers(int legalBalls) {
        return (legalBalls / BALLS_PER_OVER) + "." + (legalBalls % BALLS_PER_OVER);
    }

    public static double runRate(int runs, int legalBalls) {
        if (legalBalls <= 0) {
            return 0.0;
        }
        double rate = (runs * 6.0) / legalBalls;
        return Math.round(rate * 100.0) / 100.0;
    }
}
