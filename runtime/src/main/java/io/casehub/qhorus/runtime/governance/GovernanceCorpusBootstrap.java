package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateNamespace;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.io.InputStream;
import java.util.List;

@ApplicationScoped
public class GovernanceCorpusBootstrap {

    private static final Logger LOG = Logger.getLogger(GovernanceCorpusBootstrap.class);

    static final List<String> CORPUS_FILES = List.of(
            "corpus/governance/task.corpus.yaml",
            "corpus/governance/review.corpus.yaml",
            "corpus/governance/escalation.corpus.yaml",
            "corpus/governance/negotiation.corpus.yaml",
            "corpus/governance/implicit.corpus.yaml");

    private final InMemoryTemplateRegistry registry;
    private final QhorusConfig config;

    @Inject
    public GovernanceCorpusBootstrap(InMemoryTemplateRegistry registry,
                                     QhorusConfig config) {
        this.registry = registry;
        this.config = config;
    }

    GovernanceCorpusBootstrap() {
        this.registry = null;
        this.config = null;
    }

    void onStartup(@Observes StartupEvent event) {
        if (!config.governance().matching().enabled()) {
            LOG.info("Governance act matching disabled");
            return;
        }
        loadCorpus(registry);
    }

    static void loadCorpus(InMemoryTemplateRegistry registry) {
        int loaded = 0;
        for (String path : CORPUS_FILES) {
            try {
                InputStream is = Thread.currentThread().getContextClassLoader()
                                       .getResourceAsStream(path);
                if (is == null) {
                    LOG.warnf("Corpus file not found on classpath: %s", path);
                    continue;
                }
                try (is) {
                    TemplateNamespace ns   = CorpusLoader.loadNamespace(is);
                    List<String>      weak = PatternDiscriminator.findWeakPatterns(ns);
                    if (!weak.isEmpty()) {
                        for (String w : weak) {
                            LOG.warnf("Weak pattern (no literal anchor) stripped: %s", w);
                        }
                        ns = PatternDiscriminator.filterWeakPatterns(ns);
                        if (ns == null) {
                            LOG.warnf("All patterns in %s were weak — namespace not registered", path);
                            continue;
                        }
                    }
                    registry.register(ns);
                    loaded++;
                }
            } catch (Exception e) {
                LOG.warnf("Failed to load governance corpus '%s': %s",
                          path, e.getMessage());
            }
        }
        LOG.infof("Governance corpus bootstrap: %d namespaces loaded", loaded);
    }
}
