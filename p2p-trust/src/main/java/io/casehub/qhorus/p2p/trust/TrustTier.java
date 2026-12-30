package io.casehub.qhorus.p2p.trust;

public enum TrustTier {
    T0, T1, T2, T3, T4;

    public static TrustTier fromScore(double minimumScore, int interactionCount,
                                       TrustTierConfig config) {
        if (interactionCount == 0) return T0;
        if (minimumScore >= config.t4()) return T4;
        if (minimumScore >= config.t3()) return T3;
        if (minimumScore >= config.t2()) return T2;
        if (minimumScore >= config.t1()) return T1;
        return T0;
    }
}
