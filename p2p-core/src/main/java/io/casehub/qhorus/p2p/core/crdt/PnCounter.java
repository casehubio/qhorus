package io.casehub.qhorus.p2p.core.crdt;

import java.util.HashMap;
import java.util.Map;

public record PnCounter(Map<String, Long> increments, Map<String, Long> decrements) implements Crdt<PnCounter> {

    public PnCounter {
        increments = Map.copyOf(increments);
        decrements = Map.copyOf(decrements);
    }

    public static PnCounter zero() {
        return new PnCounter(Map.of(), Map.of());
    }

    public PnCounter increment(String agentId) {
        var updated = new HashMap<>(increments);
        updated.merge(agentId, 1L, Long::sum);
        return new PnCounter(updated, decrements);
    }

    public PnCounter decrement(String agentId) {
        var updated = new HashMap<>(decrements);
        updated.merge(agentId, 1L, Long::sum);
        return new PnCounter(increments, updated);
    }

    public long value() {
        long inc = increments.values().stream().mapToLong(Long::longValue).sum();
        long dec = decrements.values().stream().mapToLong(Long::longValue).sum();
        return inc - dec;
    }

    @Override
    public PnCounter merge(PnCounter other) {
        var mergedInc = mergeMax(increments, other.increments);
        var mergedDec = mergeMax(decrements, other.decrements);
        return new PnCounter(mergedInc, mergedDec);
    }

    private static Map<String, Long> mergeMax(Map<String, Long> a, Map<String, Long> b) {
        var result = new HashMap<>(a);
        b.forEach((k, v) -> result.merge(k, v, Math::max));
        return result;
    }
}
