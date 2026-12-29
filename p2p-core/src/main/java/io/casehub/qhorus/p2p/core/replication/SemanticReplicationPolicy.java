package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.replication.ConsistencyPolicy;
import io.casehub.qhorus.p2p.api.replication.StateReplicationStrategy;

public class SemanticReplicationPolicy implements ConsistencyPolicy {

    @Override
    public StateReplicationStrategy strategyFor(ChannelSemantic semantic) {
        return switch (semantic) {
            case APPEND -> AppendReplication.INSTANCE;
            case LAST_WRITE -> LastWriteReplication.INSTANCE;
            case COLLECT -> CollectReplication.INSTANCE;
            case BARRIER -> BarrierReplication.INSTANCE;
            case EPHEMERAL, BROADCAST -> EphemeralReplication.INSTANCE;
        };
    }
}
