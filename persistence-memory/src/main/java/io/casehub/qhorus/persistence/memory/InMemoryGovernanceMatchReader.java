package io.casehub.qhorus.persistence.memory;

import io.casehub.qhorus.api.governance.GovernanceLedgerMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
@Alternative
@Priority(1)
public class InMemoryGovernanceMatchReader implements GovernanceMatchReader {

    @Override
    public List<GovernanceLedgerMatch> findGovernanceMatches(UUID channelId, Long afterSequence,
                                                             int limit, String tenancyId) {
        return List.of();
    }
}
