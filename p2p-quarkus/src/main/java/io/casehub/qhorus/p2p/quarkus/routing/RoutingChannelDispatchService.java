package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.dispatch.ChannelDispatchService;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Alternative
@Priority(1)
public class RoutingChannelDispatchService implements ChannelDispatchService {

    private final ChannelDispatchService serverDispatch;
    private final ChannelDispatchService p2pDispatch;
    private final ChannelTopologyRegistry topologyRegistry;

    @Inject
    public RoutingChannelDispatchService(@ServerMode ChannelDispatchService serverDispatch,
                                         @P2PMode ChannelDispatchService p2pDispatch,
                                         ChannelTopologyRegistry topologyRegistry) {
        this.serverDispatch = serverDispatch;
        this.p2pDispatch = p2pDispatch;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public void dispatch(UUID channelId, MessageType type, String content,
                         String sender, String target, String correlationId,
                         Map<String, String> metadata) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverDispatch.dispatch(channelId, type, content,
                    sender, target, correlationId, metadata);
            case P2P -> p2pDispatch.dispatch(channelId, type, content,
                    sender, target, correlationId, metadata);
        }
    }

    @Override
    public void subscribe(UUID channelId, Consumer<ChannelEvent> listener) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverDispatch.subscribe(channelId, listener);
            case P2P -> p2pDispatch.subscribe(channelId, listener);
        }
    }

    @Override
    public void unsubscribe(UUID channelId, Consumer<ChannelEvent> listener) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverDispatch.unsubscribe(channelId, listener);
            case P2P -> p2pDispatch.unsubscribe(channelId, listener);
        }
    }
}
