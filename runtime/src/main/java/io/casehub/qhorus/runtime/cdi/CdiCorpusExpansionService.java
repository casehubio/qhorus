package io.casehub.qhorus.runtime.cdi;

import io.casehub.platform.api.nlp.CaseFoldingTextNormaliser;
import io.casehub.platform.api.nlp.NormalisationChain;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusExpansionService;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.qhorus.runtime.governance.WhitespaceTextNormaliser;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusExpansionService extends CorpusExpansionService {

    @Inject
    public CdiCorpusExpansionService(GovernanceMatchReader matchReader,
                                      CorpusCandidateStore candidateStore,
                                      GovernanceActMatchingService matchingService) {
        super(matchReader, candidateStore, matchingService,
                new NormalisationChain(new WhitespaceTextNormaliser(), new CaseFoldingTextNormaliser()));
    }

    CdiCorpusExpansionService() {
        super(null, null, null, null);
    }
}
