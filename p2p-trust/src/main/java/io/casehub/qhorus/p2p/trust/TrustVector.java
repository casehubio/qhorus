package io.casehub.qhorus.p2p.trust;

public record TrustVector(double competence, double reliability,
                          double integrity, double availability) {

    public double minimum() {
        return Math.min(Math.min(competence, reliability),
                       Math.min(integrity, availability));
    }
}
