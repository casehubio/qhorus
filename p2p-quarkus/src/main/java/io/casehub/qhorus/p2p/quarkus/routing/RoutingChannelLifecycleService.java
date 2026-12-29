package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelLifecycleService;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;

import java.util.UUID;

@ApplicationScoped
@Alternative
@Priority(1)
public class RoutingChannelLifecycleService implements ChannelLifecycleService {

    private final ChannelLifecycleService serverLifecycle;
    private final ChannelLifecycleService p2pLifecycle;
    private final ChannelTopologyRegistry topologyRegistry;

    @Inject
    public RoutingChannelLifecycleService(@ServerMode ChannelLifecycleService serverLifecycle,
                                           @P2PMode ChannelLifecycleService p2pLifecycle,
                                           ChannelTopologyRegistry topologyRegistry) {
        this.serverLifecycle = serverLifecycle;
        this.p2pLifecycle = p2pLifecycle;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                                   ChannelTopology topology, ChannelOptions options) {
        ChannelRef ref = switch (topology) {
            case SERVER -> serverLifecycle.findOrCreate(name, semantic, topology, options);
            case P2P -> p2pLifecycle.findOrCreate(name, semantic, topology, options);
        };
        topologyRegistry.register(ref.id(), name, topology);
        return ref;
    }

    @Override
    public ChannelRef join(String name) {
        // Try to find in P2P first (server channels use findOrCreate pattern)
        try {
            return p2pLifecycle.join(name);
        } catch (Exception e) {
            return serverLifecycle.join(name);
        }
    }

    @Override
    public void leave(UUID channelId) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverLifecycle.leave(channelId);
            case P2P -> p2pLifecycle.leave(channelId);
        }
    }

    @Override
    public void close(UUID channelId) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverLifecycle.close(channelId);
            case P2P -> p2pLifecycle.close(channelId);
        }
    }
}
