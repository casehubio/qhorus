package io.casehub.qhorus.p2p.trust;

import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;

import static org.assertj.core.api.Assertions.assertThat;

class BetaReputationPropertyTest {

    @Property
    void scoreAlwaysBounded(
            @ForAll("positiveWeights") double[] positives,
            @ForAll("positiveWeights") double[] negatives) {
        var rep = new BetaReputation();
        for (double w : positives) rep.recordPositive(w);
        for (double w : negatives) rep.recordNegative(w);
        assertThat(rep.score()).isGreaterThan(0.0).isLessThan(1.0);
    }

    @Property
    void morePositivesAlwaysHigherScore(
            @ForAll @IntRange(min = 1, max = 50) int count) {
        var fewer = new BetaReputation();
        var more = new BetaReputation();
        for (int i = 0; i < count; i++) fewer.recordPositive(1.0);
        for (int i = 0; i < count + 1; i++) more.recordPositive(1.0);
        assertThat(more.score()).isGreaterThan(fewer.score());
    }

    @Property
    void moreNegativesAlwaysLowerScore(
            @ForAll @IntRange(min = 1, max = 50) int count) {
        var fewer = new BetaReputation();
        var more = new BetaReputation();
        for (int i = 0; i < count; i++) fewer.recordNegative(1.0);
        for (int i = 0; i < count + 1; i++) more.recordNegative(1.0);
        assertThat(more.score()).isLessThan(fewer.score());
    }

    @Provide
    Arbitrary<double[]> positiveWeights() {
        return Arbitraries.doubles().between(0.01, 10.0)
                .array(double[].class).ofMinSize(0).ofMaxSize(20);
    }
}
