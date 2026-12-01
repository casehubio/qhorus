package io.casehub.qhorus.api.governance;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record UnmatchedMessage(
        UUID entryId,
        String content,
        String messageType,
        UUID channelId,
        String sender,
        Instant occurredAt,
        int occurrenceCount
) {
    public UnmatchedMessage {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(messageType, "messageType");
    }
}
