package io.casehub.qhorus.p2p.core.crdt;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;

public record LwwRegister<T>(T value, HybridLogicalClock timestamp, String agentDid) implements Crdt<LwwRegister<T>> {

    public LwwRegister<T> set(T newValue, HybridLogicalClock newTimestamp, String newAgentDid) {
        return new LwwRegister<>(newValue, newTimestamp, newAgentDid);
    }

    @Override
    public LwwRegister<T> merge(LwwRegister<T> other) {
        int cmp = timestamp.compareTo(other.timestamp);
        if (cmp > 0) {return this;}
        if (cmp < 0) {return other;}
        int didCmp = agentDid.compareTo(other.agentDid);
        if (didCmp > 0) {return this;}
        if (didCmp < 0) {return other;}
        int valueCmp = String.valueOf(value).compareTo(String.valueOf(other.value));
        return valueCmp >= 0 ? this : other;
    }
}
