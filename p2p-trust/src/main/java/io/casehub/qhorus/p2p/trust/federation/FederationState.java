package io.casehub.qhorus.p2p.trust.federation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FederationState {

    private final Map<String, FederationRecord> federations = new ConcurrentHashMap<>();
    private final FederatedDidsRegistry didsRegistry = new FederatedDidsRegistry();

    public void addFederation(FederationRecord record) {
        federations.putIfAbsent(record.meshId(), record);
    }

    public FederationRecord federation(String meshId) {
        return federations.get(meshId);
    }

    public Map<String, FederationRecord> activeFederations() {
        var result = new ConcurrentHashMap<String, FederationRecord>();
        for (var entry : federations.entrySet()) {
            if (entry.getValue().status() == FederationStatus.ACTIVE) {
                result.put(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    public Map<String, FederationRecord> allFederations() {
        return Map.copyOf(federations);
    }

    public double totalActiveDiscountFactors() {
        return federations.values().stream()
                .filter(r -> r.status() == FederationStatus.ACTIVE)
                .mapToDouble(FederationRecord::discountFactor)
                .sum();
    }

    public FederatedDidsRegistry didsRegistry() { return didsRegistry; }
}
