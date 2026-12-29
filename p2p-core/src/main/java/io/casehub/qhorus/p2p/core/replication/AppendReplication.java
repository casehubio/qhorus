package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.StateReplicationStrategy;

public final class AppendReplication implements StateReplicationStrategy {

    static final AppendReplication INSTANCE = new AppendReplication();

    @Override
    public String name() {
        return "causal-event-log";
    }
}
