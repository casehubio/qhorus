package io.casehub.qhorus.p2p.api.replication;

import io.casehub.qhorus.api.channel.ChannelSemantic;

public interface ConsistencyPolicy {

    StateReplicationStrategy strategyFor(ChannelSemantic semantic);
}
