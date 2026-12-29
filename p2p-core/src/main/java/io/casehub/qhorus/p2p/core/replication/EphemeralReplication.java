package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.StateReplicationStrategy;

public final class EphemeralReplication implements StateReplicationStrategy {

    static final EphemeralReplication INSTANCE = new EphemeralReplication();

    @Override
    public String name() {
        return "fire-and-forget";
    }
}
