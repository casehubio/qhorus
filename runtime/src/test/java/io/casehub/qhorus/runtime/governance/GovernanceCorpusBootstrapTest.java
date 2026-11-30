package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateMatch;
import org.junit.jupiter.api.Test;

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
}
