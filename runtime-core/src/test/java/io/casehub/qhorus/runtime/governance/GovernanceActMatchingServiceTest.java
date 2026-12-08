package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.CaseFoldingTextNormaliser;
import io.casehub.platform.api.nlp.NormalisationChain;
import io.casehub.platform.api.nlp.TextNormaliser;
import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateNamespace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GovernanceActMatchingServiceTest {

    private GovernanceActMatchingService service;

    private static final TextNormaliser NORMALISER =
            new NormalisationChain(new WhitespaceTextNormaliser(), new CaseFoldingTextNormaliser());

    @BeforeEach
    void setUp() {
        var registry = new InMemoryTemplateRegistry();

        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                    .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            assertNotNull(is, "Corpus file missing: " + ns);
            TemplateNamespace loaded = CorpusLoader.loadNamespace(is);
            registry.register(GovernanceActMatchingService.normalisePatterns(loaded, NORMALISER));
        }

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        service = new GovernanceActMatchingService(registry, catalogue, NORMALISER);
    }

    @Test
    void matchesAssignment_command() {
        GovernanceActMatch result = service.match(
                "assigning bug-fix-123 to agent-alpha", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("assignment", matched.templateName());
        assertEquals("bug-fix-123", matched.fields().get("task"));
        assertEquals("agent-alpha", matched.fields().get("assignee"));
    }

    @Test
    void matchesAssignment_caseInsensitive() {
        GovernanceActMatch result = service.match(
                "ASSIGNING Bug-Fix-123 TO Agent-Alpha", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("assignment", matched.templateName());
    }

    @Test
    void matchesAssignment_whitespaceVariations() {
        GovernanceActMatch result = service.match(
                "  assigning   bug-fix-123  to   agent-alpha  ", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("assignment", matched.templateName());
    }

    @Test
    void matchesAssignment_mixedCaseAndWhitespace() {
        GovernanceActMatch result = service.match(
                "  Assigning  bug-fix-123  TO  agent-alpha  ", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("assignment", matched.templateName());
    }


    @Test
    void matchesCompletionReport_done() {
        GovernanceActMatch result = service.match(
                "bug-fix-123 is complete — all tests passing", MessageType.DONE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("completion_report", matched.templateName());
    }

    @Test
    void matchesVote_response() {
        GovernanceActMatch result = service.match(
                "I vote to approve the design", MessageType.RESPONSE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:review", matched.namespace());
        assertEquals("vote", matched.templateName());
    }

    @Test
    void matchesProposal_propose() {
        GovernanceActMatch result = service.match(
                "I propose we migrate to PostgreSQL — it supports our query patterns better",
                MessageType.PROPOSE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:negotiation", matched.namespace());
        assertEquals("proposal", matched.templateName());
    }

    @Test
    void filtersOutInapplicableTypes_assignmentOnQuery() {
        GovernanceActMatch result = service.match(
                "assigning bug-fix-123 to agent-alpha", MessageType.QUERY);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                        && "assignment".equals(m.templateName()),
                "assignment template should not match QUERY type");
    }

    @Test
    void filtersOutInapplicableTypes_approvalOnQuery() {
        GovernanceActMatch result = service.match(
                "I approve the design", MessageType.QUERY);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                        && "approval".equals(m.templateName()),
                "approval template should not match QUERY type");
    }

    @Test
    void implicitCommitment_matchesAnyType() {
        GovernanceActMatch result = service.match(
                "I'll handle the deployment", MessageType.STATUS);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:implicit", matched.namespace());
        assertEquals("implicit_commitment", matched.templateName());
    }

    @Test
    void unmatched_arbitraryContent() {
        GovernanceActMatch result = service.match(
                "The weather is nice today", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Unmatched.class, result);
    }

    @Test
    void nullContent_returnsUnmatched() {
        GovernanceActMatch result = service.match(null, MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Unmatched.class, result);
    }

    @Test
    void matchesEscalation_command() {
        GovernanceActMatch result = service.match(
                "escalating deployment failure to ops-lead",
                MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:escalation", matched.namespace());
        assertEquals("escalation", matched.templateName());
    }

    @Test
    void adversarial_arbitraryContent_notMatchedAsVote_response() {
        GovernanceActMatch result = service.match(
                "The deployment completed successfully", MessageType.RESPONSE);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                    && "vote".equals(m.templateName()),
                    "Arbitrary content should not match vote template on RESPONSE");
    }

    @Test
    void adversarial_emDashContent_notMatchedAsVote() {
        GovernanceActMatch result = service.match(
                "bug-fix-123 is complete — all tests passing", MessageType.RESPONSE);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                    && "vote".equals(m.templateName()),
                    "Em-dash separated content should not match vote template");
    }

    @Test
    void adversarial_iPrefix_notMatchedAsVote() {
        GovernanceActMatch result = service.match(
                "I need help with the deployment pipeline", MessageType.RESPONSE);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                    && "vote".equals(m.templateName()),
                    "Content starting with 'I' should not match vote template");
    }

    @Test
    void adversarial_shortContent_notMatchedAsVote() {
        GovernanceActMatch result = service.match(
                "done", MessageType.DONE);
        assertFalse(result instanceof GovernanceActMatch.Matched m
                    && "vote".equals(m.templateName()),
                    "Short content should not match vote template");
    }

}
