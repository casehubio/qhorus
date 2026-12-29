package io.casehub.qhorus.api.dispatch;

import io.casehub.qhorus.api.message.MessageType;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ChannelEvent(
    UUID channelId,
    String channelName,
    String sender,
    MessageType type,
    String content,
    String correlationId,
    String target,
    Map<String, String> metadata,
    Instant timestamp
) {}
