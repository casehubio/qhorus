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
        int currentDepth = commitmentDepths.getOrDefault(commitmentId, 0);
        int newDepth = currentDepth + 1;

        if (pseudonymousMode && newDepth > MAX_DEPTH) {
            return false;
        }

        commitmentDepths.put(commitmentId, newDepth);
        return true;
    }

    public int depth(String commitmentId) {
        return commitmentDepths.getOrDefault(commitmentId, 0);
    }
}
