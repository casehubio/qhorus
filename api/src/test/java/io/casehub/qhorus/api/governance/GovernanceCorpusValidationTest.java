package io.casehub.qhorus.api.governance;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.TemplateNamespace;

class GovernanceCorpusValidationTest {

    private static final Path CORPUS_DIR = Path.of("src/main/resources/corpus/governance");

    @Test
    void allCorpusFilesParse() {
        List<TemplateNamespace> namespaces = CorpusLoader.loadDirectory(CORPUS_DIR);
        assertEquals(5, namespaces.size());
    }

    @Test
    void reviewNamespace_containsFourTemplates() {
        var ns = loadNamespace("review");
        assertEquals("governance:review", ns.name());
        assertEquals(4, ns.templates().size());
        assertTrue(ns.templates().containsKey("vote"));
        assertTrue(ns.templates().containsKey("approval"));
        assertTrue(ns.templates().containsKey("review_request"));
        assertTrue(ns.templates().containsKey("rejection"));
    }

    @Test
    void taskNamespace_containsThreeTemplates() {
        var ns = loadNamespace("task");
        assertEquals("governance:task", ns.name());
        assertEquals(3, ns.templates().size());
        assertTrue(ns.templates().containsKey("assignment"));
        assertTrue(ns.templates().containsKey("completion_report"));
        assertTrue(ns.templates().containsKey("delegation"));
    }

    @Test
    void escalationNamespace_containsOneTemplate() {
        var ns = loadNamespace("escalation");
        assertEquals("governance:escalation", ns.name());
        assertEquals(1, ns.templates().size());
    }

    @Test
    void negotiationNamespace_containsOneTemplate() {
        var ns = loadNamespace("negotiation");
        assertEquals("governance:negotiation", ns.name());
        assertEquals(1, ns.templates().size());
    }

    @Test
    void implicitNamespace_containsTwoTemplates() {
        var ns = loadNamespace("implicit");
        assertEquals("governance:implicit", ns.name());
        assertEquals(2, ns.templates().size());
        assertTrue(ns.templates().containsKey("implicit_commitment"));
        assertTrue(ns.templates().containsKey("implicit_agreement"));
    }

    @Test
    void eachTemplateHasAtLeast15Patterns() {
        List<TemplateNamespace> namespaces = CorpusLoader.loadDirectory(CORPUS_DIR);
        for (var ns : namespaces) {
            for (var entry : ns.templates().entrySet()) {
                assertTrue(entry.getValue().patterns().size() >= 15,
                        ns.name() + ":" + entry.getKey()
                        + " has only " + entry.getValue().patterns().size() + " patterns");
            }
        }
    }

    private TemplateNamespace loadNamespace(String name) {
        return CorpusLoader.loadNamespace(
                CORPUS_DIR.resolve(name + ".corpus.yaml"));
    }
}
