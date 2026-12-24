package com.krikbuzz.commentary;

import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;

/**
 * Deterministic commentary lines from one ball's data only. The variant is
 * chosen by seq, so the same ball always gets the same line and consecutive
 * balls get different phrasings.
 */
public final class CommentaryTemplates {

    private static final int VARIANTS = 3;

    private CommentaryTemplates() {
    }

    public static String line(BallView ball) {
        int variant = Math.floorMod(ball.seq(), VARIANTS);
        String batter = safe(ball.batter());
        String bowler = safe(ball.bowler());
        if (ball.wicket()) {
            String kind = ball.wicketKind() == null || ball.wicketKind().isBlank()
                    ? ""
                    : " (" + ball.wicketKind() + ")";
            return switch (variant) {
                case 0 -> "Wicket! " + bowler + " removes " + batter + kind + ".";
                case 1 -> "That is out! " + batter + " departs" + kind
                        + ", a wicket for " + bowler + ".";
                default -> "Big wicket for " + bowler + ", " + batter + " has to go"
                        + kind + ".";
            };
        }
        ExtraType extra = ball.extraType() == null ? ExtraType.NONE : ball.extraType();
        int extraRuns = ball.extraRuns();
        switch (extra) {
            case WIDE:
                return switch (variant) {
                    case 0 -> "Wide called, " + extraRuns + " " + runWord(extraRuns) + ".";
                    case 1 -> "That is a wide from " + bowler + ", " + extraRuns + " "
                            + runWord(extraRuns) + " added.";
                    default -> "Wide! " + bowler + " strays, " + extraRuns + " "
                            + runWord(extraRuns) + ".";
                };
            case NOBALL:
                return switch (variant) {
                    case 0 -> "No-ball! " + extraRuns + " " + runWord(extraRuns) + " added.";
                    case 1 -> "No-ball called on " + bowler + ", " + extraRuns + " "
                            + runWord(extraRuns) + ".";
                    default -> "That is a no-ball from " + bowler + ", " + extraRuns + " "
                            + runWord(extraRuns) + ".";
                };
            case BYE:
                return switch (variant) {
                    case 0 -> "Byes, " + extraRuns + " " + runWord(extraRuns) + " off " + bowler + ".";
                    case 1 -> "They run " + extraRuns + " bye" + pluralS(extraRuns) + ".";
                    default -> batter + " and the runner take " + extraRuns + " bye"
                            + pluralS(extraRuns) + ".";
                };
            case LEGBYE:
                return switch (variant) {
                    case 0 -> "Leg-byes, " + extraRuns + " " + runWord(extraRuns) + ".";
                    case 1 -> "Off the pads for " + extraRuns + " leg-bye" + pluralS(extraRuns) + ".";
                    default -> batter + " adds " + extraRuns + " leg-bye" + pluralS(extraRuns) + ".";
                };
            default:
                break;
        }
        int runs = ball.runs();
        if (runs == 0) {
            return switch (variant) {
                case 0 -> bowler + " bowls to " + batter + ", no run.";
                case 1 -> "Dot ball from " + bowler + " to " + batter + ".";
                default -> bowler + " keeps " + batter + " quiet with a dot ball.";
            };
        }
        if (runs == 4) {
            return switch (variant) {
                case 0 -> "Four! " + batter + " punches " + bowler + " away for four.";
                case 1 -> "That is four runs for " + batter + " off " + bowler + ".";
                default -> "Boundary! " + batter + " takes four off " + bowler + ".";
            };
        }
        if (runs == 6) {
            return switch (variant) {
                case 0 -> "Six! " + batter + " launches " + bowler + " over the ropes.";
                case 1 -> "That is a maximum for " + batter + " off " + bowler + ".";
                default -> "Six runs! " + batter + " clears the fence off " + bowler + ".";
            };
        }
        return switch (variant) {
            case 0 -> batter + " takes " + runs + " " + runWord(runs) + " off " + bowler + ".";
            case 1 -> batter + " works " + bowler + " away for " + runs + " "
                    + runWord(runs) + ".";
            default -> runs + " " + runWord(runs) + " to " + batter + " off " + bowler + ".";
        };
    }

    private static String safe(String value) {
        return value == null ? "the batter" : value;
    }

    private static String runWord(int runs) {
        return runs == 1 ? "run" : "runs";
    }

    private static String pluralS(int amount) {
        return amount == 1 ? "" : "s";
    }
}
