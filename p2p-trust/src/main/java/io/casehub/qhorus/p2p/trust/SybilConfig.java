package io.casehub.qhorus.p2p.trust;

public record SybilConfig(double diversityThreshold,
                           int maxEventsPerWindow,
                           long windowMs) {

    public static final long ONE_DAY_MS = 86_400_000L;

    public static SybilConfig defaults() {
        return new SybilConfig(0.3, 3, ONE_DAY_MS);
    }

    public static SybilConfig disabled() {
        return new SybilConfig(0.0, Integer.MAX_VALUE, Long.MAX_VALUE);
    }
}
