package io.casehub.qhorus.api.dispatch;

import io.casehub.qhorus.api.message.MessageType;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public interface ChannelDispatchService {

    void dispatch(UUID channelId, MessageType type, String content,
                  String sender, String target, String correlationId,
                  Map<String, String> metadata);

    void subscribe(UUID channelId, Consumer<ChannelEvent> listener);

    void unsubscribe(UUID channelId, Consumer<ChannelEvent> listener);
}
