package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class BetaReputationTest {

    @Test
    void priorIsPointFive() {
        var rep = new BetaReputation();
        assertThat(rep.score()).isCloseTo(0.5, within(1e-9));
        assertThat(rep.interactionCount()).isZero();
    }

    @Test
    void positiveOutcomesIncreaseScore() {
        var rep = new BetaReputation();
        for (int i = 0; i < 5; i++) rep.recordPositive(1.0);
        assertThat(rep.score()).isCloseTo(6.0 / 7.0, within(1e-9));
        assertThat(rep.interactionCount()).isEqualTo(5);
    }

    @Test
    void negativeOutcomesDecreaseScore() {
        var rep = new BetaReputation();
        for (int i = 0; i < 5; i++) rep.recordPositive(1.0);
        for (int i = 0; i < 5; i++) rep.recordNegative(1.0);
        assertThat(rep.score()).isCloseTo(6.0 / 12.0, within(1e-9));
    }

    @Test
    void weightedOutcomes() {
        var rep = new BetaReputation();
        rep.recordPositive(3.0);
        assertThat(rep.score()).isCloseTo(4.0 / 5.0, within(1e-9));
    }

    @Test
    void forgettingFactorDecaysOldEvidence() {
        var rep = new BetaReputation(0.9);
        for (int i = 0; i < 10; i++) rep.recordPositive(1.0);
        assertThat(rep.score()).isGreaterThan(0.5);

        for (int i = 0; i < 100; i++) rep.applyDecayCycle();
        for (int i = 0; i < 3; i++) rep.recordNegative(1.0);
        assertThat(rep.score()).isLessThan(0.5);
    }

    @Test
    void recoveryFromPoorStart() {
        var rep = new BetaReputation(0.95);
        for (int i = 0; i < 5; i++) rep.recordNegative(1.0);
        assertThat(rep.score()).isLessThan(0.5);

        for (int i = 0; i < 20; i++) {
            rep.applyDecayCycle();
            rep.recordPositive(1.0);
        }
        assertThat(rep.score()).isGreaterThan(0.5);
    }

    @Test
    void rAndSAccessors() {
        var rep = new BetaReputation();
        rep.recordPositive(2.0);
        rep.recordNegative(1.0);
        assertThat(rep.r()).isCloseTo(2.0, within(1e-9));
        assertThat(rep.s()).isCloseTo(1.0, within(1e-9));
    }

    @Test
    void condemn_drives_score_to_zero() {
        var rep = new BetaReputation();
        rep.recordPositive(100.0);
        assertThat(rep.score()).isGreaterThan(0.9);

        rep.condemn();
        assertThat(rep.score()).isLessThan(0.001);
    }

    @Test
    void condemn_is_idempotent() {
        var rep = new BetaReputation();
        rep.condemn();
        double first = rep.score();
        rep.condemn();
        assertThat(rep.score()).isEqualTo(first);
    }
}
