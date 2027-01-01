package io.casehub.qhorus.p2p.trust;

/**
 * Beta reputation system (Jøsang 2002). Models reputation as Beta(r+1, s+1)
 * where r = positive evidence, s = negative evidence. Prior Beta(1,1) = 0.5.
 */
public class BetaReputation {

    private double r;
    private double s;
    private final double lambda;
    private int interactionCount;

    public BetaReputation() {
        this(1.0);
    }

    public BetaReputation(double lambda) {
        this.r = 0;
        this.s = 0;
        this.lambda = lambda;
        this.interactionCount = 0;
    }

    public double score() {
        return (r + 1) / (r + s + 2);
    }

    public void recordPositive(double weight) {
        r += weight;
        interactionCount++;
    }

    public void recordNegative(double weight) {
        s += weight;
        interactionCount++;
    }

    public void applyDecayCycle() {
        r *= lambda;
        s *= lambda;
    }

    public int interactionCount() {
        return interactionCount;
    }

    public double r() {
        return r;
    }

    public double s() {
        return s;
    }

    public void condemn() {
        s = 1_000_000;
    }
}
