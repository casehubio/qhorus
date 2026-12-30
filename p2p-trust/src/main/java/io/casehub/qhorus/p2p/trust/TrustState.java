package io.casehub.qhorus.p2p.trust;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class TrustState {

    private final Map<String, DidTrustRecord> records = new ConcurrentHashMap<>();

    public DidTrustRecord forDid(String did) {
        return records.computeIfAbsent(did, k -> new DidTrustRecord());
    }

    public Map<String, DidTrustRecord> allRecords() {
        return Map.copyOf(records);
    }
}
