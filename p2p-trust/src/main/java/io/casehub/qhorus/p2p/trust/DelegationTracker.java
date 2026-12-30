package io.casehub.qhorus.p2p.trust;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DelegationTracker {

    public static final int MAX_DEPTH = 2;

    private final Map<String, Integer> commitmentDepths = new ConcurrentHashMap<>();
    private final boolean pseudonymousMode;

    public DelegationTracker(boolean pseudonymousMode) {
        this.pseudonymousMode = pseudonymousMode;
    }

    public boolean recordDelegation(String commitmentId, String fromDid, String toDid) {
        var ref = new boolean[]{false};
        commitmentDepths.compute(commitmentId, (k, v) -> {
            int current = v == null ? 0 : v;
            int next    = current + 1;
            if (pseudonymousMode && next > MAX_DEPTH) {
                ref[0] = false;
                return current;
            }
            ref[0] = true;
            return next;
        });
        return ref[0];
    }

    public int depth(String commitmentId) {
        return commitmentDepths.getOrDefault(commitmentId, 0);
    }
}
