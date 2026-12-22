package com.krikbuzz.scoreboard;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class InningsStateTest {

    @Test
    void wideAndNoBallAreNotLegalBalls() {
        InningsState state = new InningsState(1);
        state.addDelivery(1, false, false); // wide
        assertThat(state.legalBalls()).isZero();
        assertThat(state.overs()).isEqualTo("0.0");
        assertThat(state.runs()).isEqualTo(1);

        state.addDelivery(1, false, false); // no-ball
        assertThat(state.legalBalls()).isZero();
        assertThat(state.runs()).isEqualTo(2);
        assertThat(state.over()).isZero();
        assertThat(state.ballInOver()).isEqualTo(1);
    }

    @Test
    void sixLegalBallsMakeAnOverAndOversShowZeroPointFiveThenOnePointZero() {
        InningsState state = new InningsState(1);
        for (int i = 0; i < 5; i++) {
            state.addDelivery(1, false, true);
        }
        assertThat(state.overs()).isEqualTo("0.5");
        assertThat(state.over()).isZero();
        assertThat(state.ballInOver()).isEqualTo(6);
        assertThat(state.complete()).isFalse();

        state.addDelivery(1, false, true);
        assertThat(state.overs()).isEqualTo("1.0");
        assertThat(state.over()).isEqualTo(1);
        assertThat(state.ballInOver()).isEqualTo(1);
    }

    @Test
    void oversNeverShowSix() {
        InningsState state = new InningsState(1);
        for (int i = 0; i < 29; i++) {
            state.addDelivery(0, false, true);
        }
        assertThat(state.overs()).isEqualTo("4.5");
        state.addDelivery(0, false, true);
        assertThat(state.overs()).isEqualTo("5.0");
    }

    @Test
    void nonLegalBallDoesNotMoveTheOverOrBallSlot() {
        InningsState state = new InningsState(1);
        for (int i = 0; i < 4; i++) {
            state.addDelivery(0, false, true);
        }
        state.addDelivery(1, false, false); // wide
        assertThat(state.overs()).isEqualTo("0.4");
        assertThat(state.over()).isZero();
        assertThat(state.ballInOver()).isEqualTo(5);
    }

    @Test
    void runRateIsZeroWhenThereAreNoLegalBalls() {
        InningsState state = new InningsState(1);
        state.addDelivery(3, false, false); // wide adds runs only
        assertThat(state.runs()).isEqualTo(3);
        assertThat(state.legalBalls()).isZero();
        assertThat(state.runRate()).isZero();
    }

    @Test
    void runRateUsesOnlyLegalBalls() {
        InningsState state = new InningsState(1);
        state.addDelivery(10, false, true);
        state.addDelivery(2, false, false); // wide
        assertThat(state.runs()).isEqualTo(12);
        assertThat(state.legalBalls()).isEqualTo(1);
        assertThat(state.runRate()).isEqualTo(72.0);
    }

    @Test
    void wicketsAreCounted() {
        InningsState state = new InningsState(1);
        state.addDelivery(0, true, true);
        state.addDelivery(4, false, true);
        state.addDelivery(0, true, true);
        assertThat(state.wickets()).isEqualTo(2);
        assertThat(state.legalBalls()).isEqualTo(3);
        assertThat(state.complete()).isFalse();
    }

    @Test
    void inningsEndsAtTenWickets() {
        InningsState state = new InningsState(1);
        for (int i = 0; i < 9; i++) {
            state.addDelivery(0, true, true);
        }
        assertThat(state.complete()).isFalse();
        state.addDelivery(0, true, true);
        assertThat(state.wickets()).isEqualTo(10);
        assertThat(state.complete()).isTrue();
    }

    @Test
    void inningsEndsAtTwentyOvers() {
        InningsState state = new InningsState(1);
        for (int i = 0; i < 119; i++) {
            state.addDelivery(1, false, true);
        }
        assertThat(state.overs()).isEqualTo("19.5");
        assertThat(state.complete()).isFalse();

        state.addDelivery(1, false, true);
        assertThat(state.legalBalls()).isEqualTo(120);
        assertThat(state.overs()).isEqualTo("20.0");
        assertThat(state.complete()).isTrue();
    }
}
