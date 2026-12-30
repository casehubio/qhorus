package io.casehub.qhorus.p2p.trust;

public record TrustTierConfig(double t1, double t2, double t3, double t4) {

    public static TrustTierConfig defaults() {
        return new TrustTierConfig(0.2, 0.5, 0.8, 0.95);
    }
}
