package io.casehub.qhorus.p2p.standalone.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.message.MessageView;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class MessageViewProjection implements EventLogProjection<List<MessageView>> {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final UUID channelId;

    public MessageViewProjection(String channelName) {
        this.channelId = UUID.nameUUIDFromBytes(channelName.getBytes());
    }

    @Override
    public List<MessageView> identity() {
        return List.of();
    }

    @Override
    public List<MessageView> apply(List<MessageView> state, EventLogEntry entry) {
        if (entry.domain() != EventDomain.MESSAGE) {
            return state;
        }

        try {
            MessageType type = MessageType.valueOf(entry.eventType());
            String content = null;
            String correlationId = null;
            String target = null;

            String payloadStr = entry.payload();
            if (payloadStr != null && payloadStr.startsWith("{")) {
                var tree = MAPPER.readTree(payloadStr);
                content = tree.has("content") && !tree.get("content").isNull() ? tree.get("content").asText() : null;
                correlationId = tree.has("correlationId") && !tree.get("correlationId").isNull() ? tree.get("correlationId").asText() : null;
                target = tree.has("target") && !tree.get("target").isNull() ? tree.get("target").asText() : null;
            } else {
                content = payloadStr;
            }

            long idFromHash = Math.abs(ByteBuffer.wrap(entry.hash().bytes(), 0, 8).getLong());

            MessageView view = new MessageView(
                    idFromHash,
                    channelId,
                    entry.agentDid(),
                    type,
                    content,
                    payloadStr,
                    correlationId,
                    null,
                    target,
                    null,
                    List.of(),
                    null,
                    Instant.ofEpochMilli(entry.timestamp().physicalMs()),
                    null,
                    0
            );

            var result = new ArrayList<>(state);
            result.add(view);
            return List.copyOf(result);
        } catch (Exception e) {
            return state;
        }
    }
}
