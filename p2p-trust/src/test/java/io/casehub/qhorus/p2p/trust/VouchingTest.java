package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VouchingTest {

    private final TrustTierConfig config = TrustTierConfig.defaults();
    private final VouchPolicy policy = new VouchPolicy();

    @Test
    void t3CanVouch() {
        var voucher = buildRecord(20);
        assertThat(voucher.tier(config)).isEqualTo(TrustTier.T4);
        assertThat(policy.canVouch(voucher, config)).isTrue();
    }

    @Test
    void t2CannotVouch() {
        var voucher = buildRecord(2);
        assertThat(voucher.tier(config)).isEqualTo(TrustTier.T2);
        assertThat(policy.canVouch(voucher, config)).isFalse();
    }

    @Test
    void voucheeTrustSeedIsDiscounted() {
        var voucher = buildRecord(20);
        double seed = policy.computeSeed(voucher);
        assertThat(seed).isGreaterThan(0.0);
        assertThat(seed).isLessThan(voucher.trustVector().minimum());
    }

    @Test
    void voucherPenalizedWhenVoucheeMisbehaves() {
        var vouchee = new DidTrustRecord();
        for (int i = 0; i < 5; i++) {
            vouchee.reputation(TrustDimension.RELIABILITY).recordNegative(1.0);
        }
        double penalty = policy.computeVoucherPenalty(vouchee, config, 0.3);
        assertThat(penalty).isGreaterThan(0.0);
    }

    @Test
    void voucherNotPenalizedWhenVoucheePerformsWell() {
        var vouchee = buildRecord(5);
        double penalty = policy.computeVoucherPenalty(vouchee, config, 0.3);
        assertThat(penalty).isEqualTo(0.0);
    }

    private DidTrustRecord buildRecord(int positiveCount) {
        var record = new DidTrustRecord();
        for (var dim : TrustDimension.values()) {
            for (int i = 0; i < positiveCount; i++) {
                record.reputation(dim).recordPositive(1.0);
            }
        }
        return record;
    }
}
