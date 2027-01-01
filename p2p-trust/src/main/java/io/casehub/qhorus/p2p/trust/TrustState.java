package io.casehub.qhorus.p2p.trust;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class TrustState {

    private final Map<String, DidTrustRecord> records            = new ConcurrentHashMap<>();
    private final Map<String, Set<String>>    vouchRelationships = new ConcurrentHashMap<>();
    private final double                      lambda;

    public TrustState() {
        this(1.0);
    }

    public TrustState(double lambda) {
        this.lambda = lambda;
    }

    public DidTrustRecord forDid(String did) {
        return records.computeIfAbsent(did, k -> new DidTrustRecord(lambda));
    }

    public Map<String, DidTrustRecord> allRecords() {
        return Map.copyOf(records);
    }

    public void recordVouch(String voucherDid, String voucheeDid) {
        vouchRelationships.computeIfAbsent(voucheeDid, k -> ConcurrentHashMap.newKeySet()).add(voucherDid);
    }

    public Set<String> vouchersOf(String voucheeDid) {
        return Set.copyOf(vouchRelationships.getOrDefault(voucheeDid, Set.of()));
    }
}
