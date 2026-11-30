package io.casehub.qhorus.api.governance;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record GovernanceLedgerMatch(
        UUID entryId,
        UUID channelId,
        String messageType,
        String actorId,
        String templateNamespace,
        String templateName,
        String templateFields,
        Double templateScore,
        Instant occurredAt) {

    public GovernanceLedgerMatch {
        Objects.requireNonNull(templateNamespace);
        Objects.requireNonNull(templateName);
    }
}
