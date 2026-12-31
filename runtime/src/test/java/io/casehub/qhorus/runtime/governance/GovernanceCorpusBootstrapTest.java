package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.IntentRegistry;
import io.casehub.platform.api.nlp.ManagedVariationCorpus;
import io.casehub.platform.api.nlp.VariationCorpusRegistry;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateMatch;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class GovernanceCorpusBootstrapTest {

    @Test
    void loadsAllFiveNamespaces() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        assertEquals(5, registry.namespaces().size());
        assertTrue(registry.namespaces().contains("governance:task"));
        assertTrue(registry.namespaces().contains("governance:review"));
        assertTrue(registry.namespaces().contains("governance:escalation"));
        assertTrue(registry.namespaces().contains("governance:negotiation"));
        assertTrue(registry.namespaces().contains("governance:implicit"));
    }

    @Test
    void loadedCorpusMatchesAssignment() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        TemplateMatch result = registry.match("governance:task",
                "assigning bug-fix to agent-alpha");
        assertInstanceOf(TemplateMatch.Matched.class, result);
        var matched = (TemplateMatch.Matched) result;
        assertEquals("assignment", matched.templateName());
    }

    @Test
    void loadedCorpusMatchesApproval() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        TemplateMatch result = registry.match("governance:review",
                "I approve the design");
        assertInstanceOf(TemplateMatch.Matched.class, result);
    }

    // Test cases for intent registration:
    // 1. registerIntentsFromCorpus_registersAllIntents — happy path  [x]
    // 2. registerIntentsFromCorpus_registersVariations — variations populated  [x]
    // 3. registerIntentsFromCorpus_skipsWhenNoIntentRegistry — null guard  [x]
    // 4. registerIntentsFromCorpus_parametersMappedFromVariables — params correct  [x]

    @Test
    void registerIntentsFromCorpus_registersAllIntents() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        var intentRegistry = new SimpleIntentRegistry();
        var variationCorpusRegistry = simpleVariationCorpusRegistry(registry);

        GovernanceCorpusBootstrap.registerIntentsFromCorpus(registry, intentRegistry, variationCorpusRegistry);

        for (String ns : registry.namespaces()) {
            for (var schema : registry.schemas(ns)) {
                assertTrue(intentRegistry.resolve(schema.templateName(), ns).isPresent(),
                        "Missing intent: " + ns + ":" + schema.templateName());
                var intent = intentRegistry.resolve(schema.templateName(), ns).get();
                assertEquals(schema.templateName(), intent.name());
                assertEquals(ns, intent.namespace());
            }
        }
    }

    @Test
    void registerIntentsFromCorpus_registersVariations() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        var intentRegistry = new SimpleIntentRegistry();
        var variationCorpusRegistry = simpleVariationCorpusRegistry(registry);

        GovernanceCorpusBootstrap.registerIntentsFromCorpus(registry, intentRegistry, variationCorpusRegistry);

        for (String ns : registry.namespaces()) {
            var corpus = variationCorpusRegistry.resolve(ns);
            assertTrue(corpus.isPresent(), "No corpus for " + ns);
            for (var schema : registry.schemas(ns)) {
                var variations = corpus.get().variationsOf(schema.templateName());
                assertFalse(variations.isEmpty(),
                        "No variations for " + ns + ":" + schema.templateName());
                for (String pattern : schema.patterns()) {
                    assertTrue(variations.contains(pattern),
                            "Missing variation '" + pattern + "' for " + ns + ":" + schema.templateName());
                }
            }
        }
    }

    @Test
    void registerIntentsFromCorpus_skipsWhenNoIntentRegistry() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        GovernanceCorpusBootstrap.registerIntentsFromCorpus(registry, null, null);
    }

    @Test
    void registerIntentsFromCorpus_parametersMappedFromVariables() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        var intentRegistry = new SimpleIntentRegistry();
        var variationCorpusRegistry = simpleVariationCorpusRegistry(registry);

        GovernanceCorpusBootstrap.registerIntentsFromCorpus(registry, intentRegistry, variationCorpusRegistry);

        var assignmentIntent = intentRegistry.resolve("assignment", "governance:task");
        assertTrue(assignmentIntent.isPresent());
        assertFalse(assignmentIntent.get().parameters().isEmpty(),
                "assignment intent should have parameters derived from corpus variables");
        assertTrue(assignmentIntent.get().parameters().contains("task"),
                "assignment intent should have 'task' parameter");
        assertTrue(assignmentIntent.get().parameters().contains("assignee"),
                "assignment intent should have 'assignee' parameter");
    }

    private static SimpleVariationCorpusRegistry simpleVariationCorpusRegistry(InMemoryTemplateRegistry registry) {
        var vcr = new SimpleVariationCorpusRegistry();
        for (String ns : registry.namespaces()) {
            vcr.register(ns, new SimpleVariationCorpus());
        }
        return vcr;
    }

    static class SimpleIntentRegistry implements IntentRegistry {
        private final ConcurrentHashMap<String, AtomicIntent> intents = new ConcurrentHashMap<>();

        @Override
        public void register(AtomicIntent intent) {
            intents.put(intent.namespace() + ":" + intent.name(), intent);
        }

        @Override
        public Optional<AtomicIntent> resolve(String name, String namespace) {
            return Optional.ofNullable(intents.get(namespace + ":" + name));
        }

        @Override
        public Set<AtomicIntent> allIntents(String namespace) {
            var result = new HashSet<AtomicIntent>();
            for (var e : intents.entrySet()) {
                if (e.getKey().startsWith(namespace + ":")) {
                    result.add(e.getValue());
                }
            }
            return result;
        }
    }

    static class SimpleVariationCorpusRegistry implements VariationCorpusRegistry {
        private final ConcurrentHashMap<String, ManagedVariationCorpus> corpora = new ConcurrentHashMap<>();

        @Override
        public void register(String name, ManagedVariationCorpus corpus) {
            corpora.put(name, corpus);
        }

        @Override
        public Optional<ManagedVariationCorpus> resolve(String name) {
            return Optional.ofNullable(corpora.get(name));
        }

        @Override
        public Map<String, ManagedVariationCorpus> discover() {
            return Map.copyOf(corpora);
        }

        @Override
        public boolean deregister(String name) {
            return corpora.remove(name) != null;
        }
    }

    static class SimpleVariationCorpus implements ManagedVariationCorpus {
        private final ConcurrentHashMap<String, Set<String>> canonicalToVariations = new ConcurrentHashMap<>();

        @Override
        public void register(String canonical, Set<String> variations) {
            canonicalToVariations.merge(canonical, new HashSet<>(variations), (old, nw) -> {
                old.addAll(nw);
                return old;
            });
        }

        @Override
        public Optional<String> lookup(String surfaceForm) {
            for (var e : canonicalToVariations.entrySet()) {
                if (e.getValue().contains(surfaceForm)) {
                    return Optional.of(e.getKey());
                }
            }
            return Optional.empty();
        }

        @Override
        public Set<String> variationsOf(String canonical) {
            return canonicalToVariations.getOrDefault(canonical, Set.of());
        }

        @Override
        public int size() {
            return canonicalToVariations.size();
        }

        @Override
        public boolean remove(String canonical, String surfaceForm) {
            var set = canonicalToVariations.get(canonical);
            return set != null && set.remove(surfaceForm);
        }

        @Override
        public boolean removeCanonical(String canonical) {
            return canonicalToVariations.remove(canonical) != null;
        }

        @Override
        public Set<String> allCanonicals() {
            return Set.copyOf(canonicalToVariations.keySet());
        }

        @Override
        public Set<String> search(String query) {
            return Set.of();
        }

        @Override
        public java.time.Instant lastUpdated() {
            return java.time.Instant.now();
        }
    }
}
