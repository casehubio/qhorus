package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.dispatch.ChannelDispatchService;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.P2PMode;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@ApplicationScoped
@P2PMode
public class P2PChannelDispatchService implements ChannelDispatchService {

    private final QhorusPeer peer;
    private final ChannelTopologyRegistry topologyRegistry;
    private final Map<UUID, List<Consumer<ChannelEvent>>> subscribers = new ConcurrentHashMap<>();

    @Inject
    public P2PChannelDispatchService(QhorusPeer peer, ChannelTopologyRegistry topologyRegistry) {
        this.peer = peer;
        this.topologyRegistry = topologyRegistry;
    }

    @Override
    public void dispatch(UUID channelId, MessageType type, String content,
                         String sender, String target, String correlationId,
                         Map<String, String> metadata) {
        String channelName = topologyRegistry.channelName(channelId);
        P2PChannel channel = peer.join(channelName);

        switch (type) {
            case COMMAND -> channel.sendCommand(target, content);
            case QUERY -> channel.sendQuery(target, content);
            case RESPONSE -> channel.respond(correlationId, content);
            case STATUS -> channel.sendStatus(correlationId, content);
            case DECLINE -> channel.decline(correlationId, content);
            default -> channel.dispatch(
                    io.casehub.qhorus.p2p.core.log.EventDomain.MESSAGE,
                    type.name(), content);
        }
    }

    @Override
    public void subscribe(UUID channelId, Consumer<ChannelEvent> listener) {
        subscribers.computeIfAbsent(channelId, k -> new CopyOnWriteArrayList<>()).add(listener);
    }

    @Override
    public void unsubscribe(UUID channelId, Consumer<ChannelEvent> listener) {
        List<Consumer<ChannelEvent>> list = subscribers.get(channelId);
        if (list != null) {
            list.remove(listener);
            if (list.isEmpty()) {
                subscribers.remove(channelId);
            }
        }
    }
}
