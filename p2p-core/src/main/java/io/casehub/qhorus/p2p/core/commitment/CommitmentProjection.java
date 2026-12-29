package io.casehub.qhorus.p2p.core.commitment;

import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

import java.util.HashMap;
import java.util.Map;

public class CommitmentProjection implements EventLogProjection<Map<String, CommitmentState>> {

    private final CommitmentConflictResolver resolver = new CommitmentConflictResolver();

    @Override
    public Map<String, CommitmentState> identity() {
        return Map.of();
    }

    @Override
    public Map<String, CommitmentState> apply(Map<String, CommitmentState> state, EventLogEntry entry) {
        if (!"COMMITMENT".equals(entry.domain().name())) {
            return state;
        }

        String commitmentId = extractCommitmentId(entry);
        CommitmentState newState = extractState(entry);
        if (commitmentId == null || newState == null) return state;

        var updated = new HashMap<>(state);
        CommitmentState current = updated.get(commitmentId);
        if (current == null) {
            updated.put(commitmentId, newState);
        } else {
            updated.put(commitmentId, resolver.resolve(current, newState));
        }
        return Map.copyOf(updated);
    }

    private static String extractCommitmentId(EventLogEntry entry) {
        String payload = entry.payload();
        int sep = payload.indexOf('|');
        return sep > 0 ? payload.substring(0, sep) : null;
    }

    private static CommitmentState extractState(EventLogEntry entry) {
        String payload = entry.payload();
        int sep = payload.indexOf('|');
        if (sep < 0 || sep + 1 >= payload.length()) return null;
        try {
            return CommitmentState.valueOf(payload.substring(sep + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
