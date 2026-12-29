package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.StateReplicationStrategy;

public final class LastWriteReplication implements StateReplicationStrategy {

    static final LastWriteReplication INSTANCE = new LastWriteReplication();

    @Override
    public String name() {
        return "lww-register";
    }
}
