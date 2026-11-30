package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.GovernanceLedgerMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.runtime.ledger.MessageLedgerEntryRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class JpaGovernanceMatchReader implements GovernanceMatchReader {

    private final MessageLedgerEntryRepository ledgerRepo;

    public JpaGovernanceMatchReader(MessageLedgerEntryRepository ledgerRepo) {
        this.ledgerRepo = ledgerRepo;
    }

    @Override
    public List<GovernanceLedgerMatch> findGovernanceMatches(UUID channelId, Long afterSequence,
                                                             int limit, String tenancyId) {
        return ledgerRepo.findGovernanceMatches(channelId, afterSequence, limit, tenancyId).stream()
                         .map(e -> new GovernanceLedgerMatch(
                                 e.id, e.subjectId, e.messageType, e.actorId,
                                 e.templateNamespace, e.templateName, e.templateFields,
                                 e.templateScore, e.occurredAt))
                         .toList();
    }
}
