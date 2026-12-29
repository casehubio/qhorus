package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class ChannelEventMapper {

    private ChannelEventMapper() {}

    public static ChannelEvent fromEntry(UUID channelId, String channelName, EventLogEntry entry) {
        if (entry.domain() != EventDomain.MESSAGE) {
            return null;
        }

        MessageType type;
        try {
            type = MessageType.valueOf(entry.eventType());
        } catch (IllegalArgumentException e) {
            return null;
        }

        MessagePayload payload = MessagePayload.fromJson(entry.payload());

        return new ChannelEvent(
                channelId,
                channelName,
                entry.agentDid(),
                type,
                payload != null ? payload.content() : null,
                payload != null ? payload.correlationId() : null,
                payload != null ? payload.target() : null,
                payload != null ? payload.headers() : Map.of(),
                Instant.ofEpochMilli(entry.timestamp().physicalMs())
        );
    }
}
