package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.StateReplicationStrategy;

public final class CollectReplication implements StateReplicationStrategy {

    static final CollectReplication INSTANCE = new CollectReplication();

    @Override
    public String name() {
        return "crdt-set";
    }
}
