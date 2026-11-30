package io.casehub.qhorus.runtime.cdi;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.store.CommitmentReader;
import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.governance.GovernanceActDetector;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class CdiGovernanceActDetector {

    private final GovernanceActDetector delegate;
    private final QhorusConfig config;

    @Inject
    public CdiGovernanceActDetector(GovernanceActMatchingService matchingService,
                                     CommitmentReader commitmentReader,
                                     ObjectMapper objectMapper,
                                     QhorusConfig config) {
        this.delegate = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);
        this.config = config;
    }

    CdiGovernanceActDetector() {
        this.delegate = null;
        this.config = null;
    }

    public List<DispatchAdvisory> detect(String content, MessageType type,
                                          String sender, UUID channelId) {
        if (!config.governance().matching().enabled()) return List.of();
        return delegate.detect(content, type, sender, channelId);
    }
}
