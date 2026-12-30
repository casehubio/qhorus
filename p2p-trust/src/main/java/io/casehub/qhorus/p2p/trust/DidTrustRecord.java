package io.casehub.qhorus.p2p.trust;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DidTrustRecord {

    private final EnumMap<TrustDimension, BetaReputation> dimensions;
    private final Map<String, BetaReputation> capabilityCompetence;

    public DidTrustRecord() {
        this.dimensions = new EnumMap<>(TrustDimension.class);
        for (var dim : TrustDimension.values()) {
            dimensions.put(dim, new BetaReputation());
        }
        this.capabilityCompetence = new ConcurrentHashMap<>();
    }

    public BetaReputation reputation(TrustDimension dim) {
        return dimensions.get(dim);
    }

    public BetaReputation forCapability(String capability) {
        return capabilityCompetence.computeIfAbsent(capability,
            k -> new BetaReputation());
    }

    public TrustVector trustVector() {
        return new TrustVector(
            dimensions.get(TrustDimension.COMPETENCE).score(),
            dimensions.get(TrustDimension.RELIABILITY).score(),
            dimensions.get(TrustDimension.INTEGRITY).score(),
            dimensions.get(TrustDimension.AVAILABILITY).score());
    }

    public TrustTier tier(TrustTierConfig config) {
        return TrustTier.fromScore(trustVector().minimum(),
            interactionCount(), config);
    }

    public int interactionCount() {
        return dimensions.values().stream()
            .mapToInt(BetaReputation::interactionCount).sum();
    }
}
