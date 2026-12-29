package io.casehub.qhorus.runtime.dispatch;

import io.casehub.platform.api.identity.ActorType;
import io.casehub.qhorus.api.dispatch.ChannelDispatchService;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.message.MessageDispatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.message.MessageService;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@ApplicationScoped
@DefaultBean
@ServerMode
public class ServerChannelDispatchService implements ChannelDispatchService {

    private final MessageService messageService;
    private final Map<UUID, List<Consumer<ChannelEvent>>> subscribers = new ConcurrentHashMap<>();

    @Inject
    public ServerChannelDispatchService(MessageService messageService) {
        this.messageService = messageService;
    }

    @Override
    public void dispatch(UUID channelId, MessageType type, String content,
                         String sender, String target, String correlationId,
                         Map<String, String> metadata) {
        MessageDispatch dispatch = MessageDispatch.builder()
                .channelId(channelId)
                .type(type)
                .content(content)
                .sender(sender)
                .target(target)
                .correlationId(correlationId)
                .actorType(ActorType.AGENT)
                .build();

        messageService.dispatch(dispatch);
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

    public boolean hasSubscribers(UUID channelId) {
        List<Consumer<ChannelEvent>> list = subscribers.get(channelId);
        return list != null && !list.isEmpty();
    }
}
