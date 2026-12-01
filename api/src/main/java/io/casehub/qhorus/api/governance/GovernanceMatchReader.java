package io.casehub.qhorus.api.governance;

import java.util.List;
import java.util.UUID;

public interface GovernanceMatchReader {

    List<GovernanceLedgerMatch> findGovernanceMatches(UUID channelId, Long afterSequence, int limit, String tenancyId);

    default List<UnmatchedMessage> findUnmatchedMessages(UUID channelId, Long afterEntryId,
                                                         int limit, String tenancyId) {
        return List.of();
    }

}
