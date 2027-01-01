package io.casehub.qhorus.p2p.trust;

public record DecayConfig(double lambda, long decayIntervalMs) {

    public static final long ONE_DAY_MS = 86_400_000L;

    public static DecayConfig defaults() {
        return new DecayConfig(0.95, ONE_DAY_MS);
    }

    public static DecayConfig disabled() {
        return new DecayConfig(1.0, Long.MAX_VALUE);
    }

    public int cyclesBetween(long fromMs, long toMs) {
        if (fromMs < 0 || toMs <= fromMs || decayIntervalMs == Long.MAX_VALUE) {
            return 0;
        }
        return (int) ((toMs - fromMs) / decayIntervalMs);
    }
}
