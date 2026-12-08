package io.casehub.qhorus.runtime.cdi;

import io.casehub.platform.api.nlp.CaseFoldingTextNormaliser;
import io.casehub.platform.api.nlp.NormalisationChain;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.qhorus.runtime.governance.WhitespaceTextNormaliser;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiGovernanceActMatchingService extends GovernanceActMatchingService {

    @Inject
    public CdiGovernanceActMatchingService(InMemoryTemplateRegistry registry,
                                            GovernanceActCatalogue catalogue) {
        super(registry, catalogue,
                new NormalisationChain(new WhitespaceTextNormaliser(), new CaseFoldingTextNormaliser()));
    }

    CdiGovernanceActMatchingService() {
        super(null, null);
    }
}
