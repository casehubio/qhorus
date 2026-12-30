package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.ChannelMergeStrategy;

public final class EphemeralReplication implements ChannelMergeStrategy {

    static final EphemeralReplication INSTANCE = new EphemeralReplication();

    @Override
    public String name() {
        return "fire-and-forget";
    }
}
