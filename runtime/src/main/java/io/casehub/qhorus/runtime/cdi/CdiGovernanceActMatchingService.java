package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiGovernanceActMatchingService extends GovernanceActMatchingService {

    @Inject
    public CdiGovernanceActMatchingService(InMemoryTemplateRegistry registry,
                                            GovernanceActCatalogue catalogue) {
        super(registry, catalogue);
    }

    CdiGovernanceActMatchingService() {
        super(null, null);
    }
}
