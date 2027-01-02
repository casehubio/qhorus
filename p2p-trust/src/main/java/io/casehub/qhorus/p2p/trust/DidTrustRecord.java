package io.casehub.qhorus.p2p.trust;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DidTrustRecord {

    private final EnumMap<TrustDimension, BetaReputation> dimensions;
    private final Map<String, BetaReputation>             capabilityCompetence;
    private       long                                    lastSeenMs = -1;
    private final java.util.Set<String>                   uniqueCounterparties = new java.util.HashSet<>();
    private       int                                     totalCounterpartyInteractions;
    private       long                                    windowStartMs = -1;
    private       int                                     eventsInWindow;


    public DidTrustRecord() {
        this(1.0);
    }

    public DidTrustRecord(double lambda) {
        this.dimensions = new EnumMap<>(TrustDimension.class);
        for (var dim : TrustDimension.values()) {
            dimensions.put(dim, new BetaReputation(lambda));
        }
        this.capabilityCompetence = new ConcurrentHashMap<>();
    }

    public long lastSeenMs() {
        return lastSeenMs;
    }

    public void updateLastSeen(long ms) {
        this.lastSeenMs = ms;
    }

    public void applyDecayCycles(int cycles) {
        for (int i = 0; i < cycles; i++) {
            for (var rep : dimensions.values()) {
                rep.applyDecayCycle();
            }
            for (var rep : capabilityCompetence.values()) {
                rep.applyDecayCycle();
            }
        }
    }

    public void addCounterparty(String did) {
        uniqueCounterparties.add(did);
        totalCounterpartyInteractions++;
    }

    public int uniqueCounterpartyCount() {
        return uniqueCounterparties.size();
    }

    public int totalCounterpartyInteractions() {
        return totalCounterpartyInteractions;
    }

    public int eventsInWindow() {
        return eventsInWindow;
    }

    public long windowStartMs() {
        return windowStartMs;
    }

    public void resetWindow(long startMs) {
        this.windowStartMs  = startMs;
        this.eventsInWindow = 0;
    }

    public void incrementEventsInWindow() {
        eventsInWindow++;
    }


    public BetaReputation reputation(TrustDimension dim) {
        return dimensions.get(dim);
    }

    public BetaReputation forCapability(String capability) {
        return capabilityCompetence.computeIfAbsent(capability,
                                                    k -> new BetaReputation());
    }

    public boolean hasCapability(String capability) {
        return capabilityCompetence.containsKey(capability);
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
