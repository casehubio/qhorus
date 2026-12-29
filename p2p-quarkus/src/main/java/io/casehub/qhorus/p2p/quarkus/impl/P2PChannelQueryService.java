package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelQueryService;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.dispatch.UnknownChannelException;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@P2PMode
public class P2PChannelQueryService implements ChannelQueryService {

    private final QhorusPeer peer;
    private final ChannelTopologyRegistry topologyRegistry;

    @Inject
    public P2PChannelQueryService(QhorusPeer peer, ChannelTopologyRegistry topologyRegistry) {
        this.peer = peer;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public Optional<ChannelRef> resolve(String channelNameOrId) {
        return peer.channels().stream()
                .filter(e -> e.channelName().equals(channelNameOrId)
                             || e.channelId().toString().equals(channelNameOrId))
                .findFirst()
                .map(e -> new ChannelRef(e.channelId(), e.channelName()));
    }

    @Override
    public ChannelTopology topology(UUID channelId) {
        return ChannelTopology.P2P;
    }

    @Override
    public List<ChannelEvent> history(UUID channelId, int limit) {
        String channelName = topologyRegistry.channelName(channelId);
        P2PChannel channel = peer.join(channelName);

        return channel.entries().stream()
                .map(entry -> ChannelEventMapper.fromEntry(channelId, channelName, entry))
                .filter(Objects::nonNull)
                .limit(limit)
                .toList();
    }

    @Override
    public List<ChannelRef> listChannels(String tenancyId) {
        return peer.channels().stream()
                .map(e -> new ChannelRef(e.channelId(), e.channelName()))
                .toList();
    }

    @Override
    public CommitmentState commitmentState(UUID channelId, String commitmentId) {
        String channelName = topologyRegistry.channelName(channelId);
        P2PChannel channel = peer.join(channelName);
        return channel.commitmentState(commitmentId);
    }
}
