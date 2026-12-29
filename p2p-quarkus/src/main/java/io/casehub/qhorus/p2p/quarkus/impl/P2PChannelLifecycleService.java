package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelLifecycleService;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.p2p.core.mesh.ChannelCreatedEvent;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.UUID;

@ApplicationScoped
@P2PMode
public class P2PChannelLifecycleService implements ChannelLifecycleService {

    private final QhorusPeer peer;
    private final ChannelTopologyRegistry topologyRegistry;

    @Inject
    public P2PChannelLifecycleService(QhorusPeer peer, ChannelTopologyRegistry topologyRegistry) {
        this.peer = peer;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                                   ChannelTopology topology, ChannelOptions options) {
        var p2pChannel = peer.createChannel(name, semantic);
        var channelEvent = peer.channels().stream()
                .filter(e -> e.channelName().equals(name))
                .findFirst()
                .orElseThrow();

        UUID channelId = channelEvent.channelId();
        topologyRegistry.register(channelId, name, ChannelTopology.P2P);
        return new ChannelRef(channelId, name);
    }

    @Override
    public ChannelRef join(String name) {
        peer.join(name);
        var channelEvent = peer.channels().stream()
                .filter(e -> e.channelName().equals(name))
                .findFirst()
                .orElseThrow();

        UUID channelId = channelEvent.channelId();
        topologyRegistry.register(channelId, name, ChannelTopology.P2P);
        return new ChannelRef(channelId, name);
    }

    @Override
    public void leave(UUID channelId) {
        String name = topologyRegistry.channelName(channelId);
        peer.leave(name);
    }

    @Override
    public void close(UUID channelId) {
        leave(channelId);
    }
}
