package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.ChannelMergeStrategy;

public final class BarrierReplication implements ChannelMergeStrategy {

    static final BarrierReplication INSTANCE = new BarrierReplication();

    @Override
    public String name() {
        return "threshold-vote";
    }
}
