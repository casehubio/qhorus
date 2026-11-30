package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.gateway.MessageObserver;
import io.casehub.qhorus.api.gateway.MessageReceivedEvent;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.ledger.MessageLedgerEntryRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

@ApplicationScoped
public class GovernanceActMatchingObserver implements MessageObserver {

    private static final Logger LOG = Logger.getLogger(GovernanceActMatchingObserver.class);

    @Inject
    GovernanceActMatchingService matchingService;

    @Inject
    MessageLedgerEntryRepository ledgerRepo;

    @Inject
    QhorusConfig config;

    @Inject
    ObjectMapper objectMapper;

    @Override
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void onMessage(MessageReceivedEvent event) {
        if (!config.governance().matching().enabled()) return;
        if (event.content() == null || event.messageId() == null) return;

        MessageType type = event.messageType();
        if (type == null) return;

        GovernanceActMatch result = matchingService.match(event.content(), type);

        switch (result) {
            case GovernanceActMatch.Matched m -> recordMatch(event.messageId(), m);
            case GovernanceActMatch.NearMiss n -> {
                if (config.governance().matching().logUnmatched()) {
                    LOG.warnf("Near-miss governance act in channel '%s' type %s: " +
                                    "suggested %s:%s — format: %s",
                            event.channelName(), type, n.namespace(),
                            n.suggestedTemplate(), n.suggestedFormat());
                }
            }
            case GovernanceActMatch.Unmatched u -> {
                if (config.governance().matching().logUnmatched()
                        && hasApplicableTemplates(type)) {
                    LOG.warnf("Unmatched governance act in channel '%s' type %s: %s",
                            event.channelName(), type, truncate(event.content(), 120));
                }
            }
        }
    }

    private void recordMatch(Long messageId, GovernanceActMatch.Matched match) {
        String fieldsJson = null;
        try {
            fieldsJson = objectMapper.writeValueAsString(match.fields());
        } catch (JsonProcessingException e) {
            LOG.warnf("Could not serialise template fields for message %d", messageId);
        }
        ledgerRepo.updateTemplateMatch(messageId,
                match.namespace(), match.templateName(),
                fieldsJson, match.score());
    }

    private boolean hasApplicableTemplates(MessageType type) {
        return !matchingService.resolveNamespaces(type).isEmpty();
    }

    private static String truncate(String s, int maxLen) {
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }
}
