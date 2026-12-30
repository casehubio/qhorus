package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.p2p.api.replication.ChannelMergeStrategy;

public final class AppendReplication implements ChannelMergeStrategy {

    static final AppendReplication INSTANCE = new AppendReplication();

    @Override
    public String name() {
        return "causal-event-log";
    }
}
