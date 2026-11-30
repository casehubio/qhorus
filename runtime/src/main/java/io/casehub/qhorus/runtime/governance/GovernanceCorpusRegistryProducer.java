package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class GovernanceCorpusRegistryProducer {

    @Produces
    @ApplicationScoped
    public InMemoryTemplateRegistry governanceRegistry() {
        return new InMemoryTemplateRegistry();
    }
}
