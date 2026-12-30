package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.ChannelMergeStrategy;

public final class CollectReplication implements ChannelMergeStrategy {

    static final CollectReplication INSTANCE = new CollectReplication();

    @Override
    public String name() {
        return "crdt-set";
    }
}
