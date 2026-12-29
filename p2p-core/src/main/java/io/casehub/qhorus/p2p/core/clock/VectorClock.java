package io.casehub.qhorus.p2p.core.clock;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public record VectorClock(Map<String, Long> entries) {

    public VectorClock {
        entries = Map.copyOf(entries);
    }

    public static VectorClock empty() {
        return new VectorClock(Map.of());
    }

    public static VectorClock of(Map<String, Long> entries) {
        return new VectorClock(entries);
    }

    public long get(String agentId) {
        return entries.getOrDefault(agentId, 0L);
    }

    public VectorClock increment(String agentId) {
        var updated = new HashMap<>(entries);
        updated.merge(agentId, 1L, Long::sum);
        return new VectorClock(updated);
    }

    public VectorClock merge(VectorClock other) {
        var merged = new HashMap<>(entries);
        other.entries.forEach((k, v) -> merged.merge(k, v, Math::max));
        return new VectorClock(merged);
    }

    public boolean happensBefore(VectorClock other) {
        boolean atLeastOneLess = false;
        for (String key : allKeys(other)) {
            long thisVal = get(key);
            long otherVal = other.get(key);
            if (thisVal > otherVal) return false;
            if (thisVal < otherVal) atLeastOneLess = true;
        }
        return atLeastOneLess;
    }

    public boolean isConcurrentWith(VectorClock other) {
        return !happensBeforeOrEqual(other) && !other.happensBeforeOrEqual(this);
    }


    private boolean happensBeforeOrEqual(VectorClock other) {
        for (String key : allKeys(other)) {
            if (get(key) > other.get(key)) {return false;}
        }
        return true;
    }

    private Set<String> allKeys(VectorClock other) {
        var keys = new HashSet<>(entries.keySet());
        keys.addAll(other.entries.keySet());
        return keys;
    }
}
