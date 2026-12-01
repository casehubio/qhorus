package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusApprovalService;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusApprovalService extends CorpusApprovalService {

    @Inject
    public CdiCorpusApprovalService(CorpusCandidateStore candidateStore,
                                     CorpusCandidateValidator validator,
                                     InMemoryTemplateRegistry registry,
                                     GovernanceActCatalogue catalogue) {
        super(candidateStore, validator, registry, catalogue);
    }

    CdiCorpusApprovalService() {
        super(null, null, null, null);
    }
}
