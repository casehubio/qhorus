package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Typed;

@ApplicationScoped
public class GovernanceCorpusRegistryProducer {

    @Produces
    @ApplicationScoped
    @Typed(InMemoryTemplateRegistry.class)
    public InMemoryTemplateRegistry governanceRegistry() {
        return new InMemoryTemplateRegistry();
    }
}
