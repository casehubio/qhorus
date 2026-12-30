package io.casehub.qhorus.p2p.trust;

public class VouchPolicy {

    private final double discountFactor;
    private final TrustTier minimumVoucherTier;

    public VouchPolicy() {
        this(0.3, TrustTier.T3);
    }

    public VouchPolicy(double discountFactor, TrustTier minimumVoucherTier) {
        this.discountFactor = discountFactor;
        this.minimumVoucherTier = minimumVoucherTier;
    }

    public boolean canVouch(DidTrustRecord voucher, TrustTierConfig config) {
        return voucher.tier(config).ordinal() >= minimumVoucherTier.ordinal();
    }

    public double computeSeed(DidTrustRecord voucher) {
        return voucher.trustVector().minimum() * discountFactor;
    }

    public double computeVoucherPenalty(DidTrustRecord vouchee, TrustTierConfig config,
                                        double penaltyThreshold) {
        TrustTier voucheeTier = vouchee.tier(config);
        if (voucheeTier.ordinal() < TrustTier.T1.ordinal()
                && vouchee.interactionCount() > 0) {
            double drop = vouchee.trustVector().minimum();
            if (drop < penaltyThreshold) {
                return (penaltyThreshold - drop) * 0.5;
            }
        }
        return 0.0;
    }
}
