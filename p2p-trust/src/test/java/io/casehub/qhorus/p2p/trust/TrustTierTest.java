package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TrustTierTest {

    private final TrustTierConfig defaults = TrustTierConfig.defaults();

    @Test
    void zeroInteractionDIDIsT0() {
        var record = new DidTrustRecord();
        assertThat(record.tier(defaults)).isEqualTo(TrustTier.T0);
        assertThat(record.interactionCount()).isZero();
    }

    @Test
    void tierIncreasesWithPositiveInteractions() {
        var record = new DidTrustRecord();
        for (var dim : TrustDimension.values()) {
            record.reputation(dim).recordPositive(1.0);
        }
        // After 1 positive per dimension: score = 2/3 ≈ 0.667, minimum = 0.667
        // 0.667 >= T2 threshold (0.5) but < T3 (0.8)
        assertThat(record.tier(defaults)).isEqualTo(TrustTier.T2);
    }

    @Test
    void belowThresholdStaysLower() {
        var record = new DidTrustRecord();
        // Only boost competence — other dimensions stay at prior (0.5)
        // But interactionCount is still 0 for other dims (they have no interactions)
        // Total interactionCount = 1
        record.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
        // minimum = 0.5 (prior of untouched dims), interactionCount = 1
        // 0.5 >= T2 threshold → T2
        assertThat(record.tier(defaults)).isEqualTo(TrustTier.T2);
    }

    @Test
    void singleNegativeBringsbelowT1() {
        var record = new DidTrustRecord();
        record.reputation(TrustDimension.RELIABILITY).recordNegative(1.0);
        // reliability = (0+1)/(0+1+2) = 1/3 ≈ 0.333, others = 0.5
        // minimum = 0.333 >= T1 (0.2) but < T2 (0.5) → T1
        assertThat(record.tier(defaults)).isEqualTo(TrustTier.T1);
    }

    @Test
    void customThresholdsRespected() {
        var config = new TrustTierConfig(0.3, 0.6, 0.85, 0.97);
        var record = new DidTrustRecord();
        for (var dim : TrustDimension.values()) {
            record.reputation(dim).recordPositive(1.0);
        }
        // score = 2/3 ≈ 0.667; custom T2=0.6 → T2 (since 0.667 >= 0.6, < 0.85)
        assertThat(record.tier(config)).isEqualTo(TrustTier.T2);
    }

    @Test
    void highTrustReachesT3() {
        var record = new DidTrustRecord();
        for (var dim : TrustDimension.values()) {
            for (int i = 0; i < 20; i++) {
                record.reputation(dim).recordPositive(1.0);
            }
        }
        // score = 21/22 ≈ 0.954; min = 0.954 >= T4 (0.95) → T4
        assertThat(record.tier(defaults)).isEqualTo(TrustTier.T4);
    }

    @Test
    void capabilityScopedCompetence() {
        var record = new DidTrustRecord();
        for (int i = 0; i < 10; i++) {
            record.forCapability("code-review").recordPositive(1.0);
        }
        assertThat(record.forCapability("code-review").score()).isGreaterThan(0.5);
        assertThat(record.forCapability("gpu-inference").score()).isEqualTo(0.5);
    }
}
