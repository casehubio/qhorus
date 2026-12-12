package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.CaseFoldingTextNormaliser;
import io.casehub.platform.api.nlp.IntentRegistry;
import io.casehub.platform.api.nlp.ManagedVariationCorpus;
import io.casehub.platform.api.nlp.NormalisationChain;
import io.casehub.platform.api.nlp.TextNormaliser;
import io.casehub.platform.api.nlp.VariationCorpusRegistry;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.yaml.core.resolver.VariableConstraint;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
    private final CorpusCandidateStore candidateStore;
    private final GovernanceActCatalogue catalogue;
    private final IntentRegistry intentRegistry;
    private final VariationCorpusRegistry variationCorpusRegistry;

    @Inject
    public GovernanceCorpusBootstrap(InMemoryTemplateRegistry registry,
                                     QhorusConfig config,
                                     CorpusCandidateStore candidateStore,
                                     GovernanceActCatalogue catalogue,
                                     Instance<IntentRegistry> intentRegistryInstance,
                                     Instance<VariationCorpusRegistry> variationCorpusRegistryInstance) {
        this.registry = registry;
        this.config = config;
        this.candidateStore = candidateStore;
        this.catalogue = catalogue;
        this.intentRegistry = intentRegistryInstance.isResolvable() ? intentRegistryInstance.get() : null;
        this.variationCorpusRegistry = variationCorpusRegistryInstance.isResolvable() ? variationCorpusRegistryInstance.get() : null;
    }

    GovernanceCorpusBootstrap() {
        this.registry = null;
        this.config = null;
        this.candidateStore = null;
        this.catalogue = null;
        this.intentRegistry = null;
        this.variationCorpusRegistry = null;
    }

    static final TextNormaliser CORPUS_NORMALISER =
            new NormalisationChain(new WhitespaceTextNormaliser(), new CaseFoldingTextNormaliser());

    void onStartup(@Observes StartupEvent event) {
        if (!config.governance().matching().enabled()) {
            LOG.info("Governance act matching disabled");
            return;
        }
        loadCorpus(registry, CORPUS_NORMALISER);
        loadApprovedCandidates(registry, candidateStore, catalogue, CORPUS_NORMALISER);
        registerIntentsFromCorpus(registry, intentRegistry, variationCorpusRegistry);
    }

    static void loadCorpus(InMemoryTemplateRegistry registry) {
        loadCorpus(registry, null);
    }

    static void loadCorpus(InMemoryTemplateRegistry registry, TextNormaliser normaliser) {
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
                    if (normaliser != null) {
                        ns = GovernanceActMatchingService.normalisePatterns(ns, normaliser);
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

    static void loadApprovedCandidates(InMemoryTemplateRegistry registry,
                                       CorpusCandidateStore candidateStore,
                                       GovernanceActCatalogue catalogue,
                                       TextNormaliser normaliser) {
        List<CorpusCandidate> approved = candidateStore.findApproved();
        if (approved.isEmpty()) {return;}

        Map<String, List<CorpusCandidate>> byNamespace = approved.stream()
                                                                 .collect(Collectors.groupingBy(CorpusCandidate::namespace));

        int loaded = 0;
        for (var entry : byNamespace.entrySet()) {
            String                ns         = entry.getKey();
            List<CorpusCandidate> candidates = entry.getValue();

            Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
            if (registry.namespaces().contains(ns)) {
                for (TemplateSchema schema : registry.schemas(ns)) {
                    List<String> patterns = new ArrayList<>(schema.patterns());
                    for (CorpusCandidate c : candidates) {
                        String p = normaliser != null ? normaliser.normalise(c.pattern()).canonical() : c.pattern();
                        if (c.templateName().equals(schema.templateName()) && !patterns.contains(p)) {
                            patterns.add(p);
                            loaded++;
                        }
                    }
                    defs.put(schema.templateName(), new TemplateDefinition(schema.templateName(), patterns,
                                                                           schema.variables(), null));
                }
            }

            for (CorpusCandidate c : candidates) {
                if (!defs.containsKey(c.templateName())) {
                    Map<String, VariableConstraint> vars = CorpusCandidateValidator.parseVariables(c.variables());
                    String p = normaliser != null ? normaliser.normalise(c.pattern()).canonical() : c.pattern();
                    defs.put(c.templateName(), new TemplateDefinition(c.templateName(),
                                                                      List.of(p), vars, null));
                    loaded++;
                }
                String qualifiedName = c.namespace() + ":" + c.templateName();
                if (catalogue.findByQualifiedName(qualifiedName).isEmpty()) {
                    catalogue.register(new GovernanceActTemplate(c.namespace(),
                                                                 c.templateName(), List.of(), c.applicableTypes()));
                }
            }

            if (!defs.isEmpty()) {
                registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
            }
        }
        if (loaded > 0) {
            LOG.infof("Governance corpus: %d DB-approved patterns loaded across %d namespace(s)",
                      loaded, byNamespace.size());
        }
    }

    static void registerIntentsFromCorpus(InMemoryTemplateRegistry registry,
                                           IntentRegistry intentRegistry,
                                           VariationCorpusRegistry variationCorpusRegistry) {
        if (intentRegistry == null) {
            return;
        }
        int intents = 0;
        int variations = 0;
        for (String namespace : registry.namespaces()) {
            for (TemplateSchema schema : registry.schemas(namespace)) {
                Set<String> paramNames = schema.variables() != null
                        ? new HashSet<>(schema.variables().keySet()) : Set.of();
                intentRegistry.register(new AtomicIntent(schema.templateName(), namespace, paramNames));
                intents++;

                if (variationCorpusRegistry != null && !schema.patterns().isEmpty()) {
                    ManagedVariationCorpus corpus = variationCorpusRegistry.resolve(namespace)
                            .orElse(null);
                    if (corpus != null) {
                        corpus.register(schema.templateName(), new HashSet<>(schema.patterns()));
                        variations += schema.patterns().size();
                    }
                }
            }
        }
        if (intents > 0) {
            LOG.infof("Intent registration: %d intents registered, %d variations across %d namespace(s)",
                      intents, variations, registry.namespaces().size());
        }
    }

}
