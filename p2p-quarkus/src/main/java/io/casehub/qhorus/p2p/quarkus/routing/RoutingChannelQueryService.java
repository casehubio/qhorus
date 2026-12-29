package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelQueryService;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Alternative
@Priority(1)
public class RoutingChannelQueryService implements ChannelQueryService {

    private final ChannelQueryService serverQuery;
    private final ChannelQueryService p2pQuery;
    private final ChannelTopologyRegistry topologyRegistry;

    @Inject
    public RoutingChannelQueryService(@ServerMode ChannelQueryService serverQuery,
                                       @P2PMode ChannelQueryService p2pQuery,
                                       ChannelTopologyRegistry topologyRegistry) {
        this.serverQuery = serverQuery;
        this.p2pQuery = p2pQuery;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public Optional<ChannelRef> resolve(String channelNameOrId) {
        Optional<ChannelRef> serverResult = serverQuery.resolve(channelNameOrId);
        if (serverResult.isPresent()) {
            return serverResult;
        }
        return p2pQuery.resolve(channelNameOrId);
    }

    @Override
    public ChannelTopology topology(UUID channelId) {
        return topologyRegistry.topology(channelId);
    }

    @Override
    public List<ChannelEvent> history(UUID channelId, int limit) {
        return switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverQuery.history(channelId, limit);
            case P2P -> p2pQuery.history(channelId, limit);
        };
    }

    @Override
    public List<ChannelRef> listChannels(String tenancyId) {
        List<ChannelRef> merged = new ArrayList<>();
        merged.addAll(serverQuery.listChannels(tenancyId));
        merged.addAll(p2pQuery.listChannels(tenancyId));
        return List.copyOf(merged);
    }

    @Override
    public CommitmentState commitmentState(UUID channelId, String commitmentId) {
        return switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverQuery.commitmentState(channelId, commitmentId);
            case P2P -> p2pQuery.commitmentState(channelId, commitmentId);
        };
    }
}
