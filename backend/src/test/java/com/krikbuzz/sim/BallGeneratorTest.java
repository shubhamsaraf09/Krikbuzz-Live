package com.krikbuzz.sim;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.feed.ExtraType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BallGeneratorTest {

    @Test
    void distributionIsCloseToTheTargetAndOutcomesAreConsistent() {
        BallGenerator generator = new BallGenerator(20260101L);
        int n = 20000;
        int dots = 0;
        int ones = 0;
        int twos = 0;
        int fours = 0;
        int sixes = 0;
        int wickets = 0;
        int wides = 0;
        int noballs = 0;
        int byes = 0;
        int legbyes = 0;

        for (int i = 0; i < n; i++) {
            BallGenerator.Outcome outcome = generator.next();
            switch (outcome.extraType()) {
                case WIDE -> wides++;
                case NOBALL -> noballs++;
                case BYE -> byes++;
                case LEGBYE -> legbyes++;
                case NONE -> {
                    if (outcome.wicket()) {
                        wickets++;
                    } else {
                        switch (outcome.runs()) {
                            case 0 -> dots++;
                            case 1 -> ones++;
                            case 2 -> twos++;
                            case 4 -> fours++;
                            case 6 -> sixes++;
                            default -> throw new AssertionError("Unexpected runs " + outcome.runs());
                        }
                    }
                }
                default -> throw new AssertionError("Unexpected extra " + outcome.extraType());
            }

            if (outcome.extraType() == ExtraType.WIDE || outcome.extraType() == ExtraType.NOBALL) {
                assertThat(outcome.legalBall()).isFalse();
                assertThat(outcome.runs()).isZero();
                assertThat(outcome.extraRuns()).isEqualTo(1);
                assertThat(outcome.wicket()).isFalse();
                assertThat(outcome.wicketKind()).isNull();
            } else {
                assertThat(outcome.legalBall()).isTrue();
            }
            if (outcome.extraType() == ExtraType.BYE || outcome.extraType() == ExtraType.LEGBYE) {
                assertThat(outcome.legalBall()).isTrue();
                assertThat(outcome.runs()).isZero();
                assertThat(outcome.extraRuns()).isEqualTo(1);
                assertThat(outcome.wicket()).isFalse();
                assertThat(outcome.wicketKind()).isNull();
            }
            if (outcome.wicket()) {
                assertThat(outcome.wicketKind()).isNotBlank();
                assertThat(outcome.runs()).isZero();
            } else {
                assertThat(outcome.wicketKind()).isNull();
            }
        }

        assertThat(dots / (double) n).isBetween(0.30, 0.34);    // ~32%
        assertThat(ones / (double) n).isBetween(0.27, 0.31);    // ~29%
        assertThat(twos / (double) n).isBetween(0.065, 0.095);  // ~8%
        assertThat(fours / (double) n).isBetween(0.10, 0.14);   // ~12%
        assertThat(sixes / (double) n).isBetween(0.035, 0.065); // ~5%
        assertThat(wickets / (double) n).isBetween(0.035, 0.065); // ~5%
        assertThat(wides / (double) n).isBetween(0.02, 0.04);   // ~3%
        assertThat(noballs / (double) n).isBetween(0.012, 0.028); // ~2%
        assertThat(byes / (double) n).isBetween(0.02, 0.04);    // ~3%
        assertThat(legbyes / (double) n).isBetween(0.005, 0.015); // ~1%
    }

    @Test
    void sameSeedGivesSameSequence() {
        BallGenerator first = new BallGenerator(7L);
        BallGenerator second = new BallGenerator(7L);
        List<BallGenerator.Outcome> firstOutcomes = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            BallGenerator.Outcome a = first.next();
            BallGenerator.Outcome b = second.next();
            firstOutcomes.add(a);
            assertThat(a).isEqualTo(b);
        }
        assertThat(firstOutcomes).isNotEmpty();
    }
}
