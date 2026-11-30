package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateNamespace;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GovernanceActDetectorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private GovernanceActDetector detectorWithCorpus() {
        var registry = new InMemoryTemplateRegistry();
        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                    .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            registry.register(CorpusLoader.loadNamespace(is));
        }
        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var matchingService = new GovernanceActMatchingService(registry, catalogue);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor(anyString(), any(UUID.class)))
                .thenReturn(List.of());
        return new GovernanceActDetector(matchingService, commitmentReader, objectMapper);
    }

    @Test
    void matched_producesAdvisoryWithTemplateEvidence() {
        var detector = detectorWithCorpus();

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID());

        assertThat(advisories).hasSizeGreaterThanOrEqualTo(1);
        var advisory = advisories.get(0);
        assertThat(advisory.source()).isEqualTo("governance:detect");
        assertThat(advisory.severity()).isEqualTo(Severity.ADVISORY);
        assertThat(advisory.evidence()).containsEntry("template_namespace", "governance:task");
        assertThat(advisory.evidence()).containsEntry("template_name", "assignment");
        assertThat(advisory.evidence()).containsKey("template_fields");
        assertThat(advisory.evidence()).containsEntry("template_score", 1.0);
    }

    @Test
    void nearMiss_producesGuidanceAdvisory() {
        var matchingService = mock(GovernanceActMatchingService.class);
        when(matchingService.match(anyString(), any())).thenReturn(
                new GovernanceActMatch.NearMiss("governance:review", "vote",
                        "I ${decision} this ${subject}"));
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        var advisories = detector.detect("I kinda approve this", MessageType.RESPONSE,
                "agent-a", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        assertThat(advisories.get(0).evidence()).containsEntry("suggestedTemplate", "vote");
        assertThat(advisories.get(0).evidence()).containsEntry("suggestedFormat",
                "I ${decision} this ${subject}");
    }

    @Test
    void unmatched_returnsEmpty() {
        var detector = detectorWithCorpus();

        var advisories = detector.detect("The weather is nice today",
                MessageType.COMMAND, "agent-a", UUID.randomUUID());

        assertThat(advisories).isEmpty();
    }

    @Test
    void nullContent_returnsEmpty() {
        var matchingService = mock(GovernanceActMatchingService.class);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        assertThat(detector.detect(null, MessageType.COMMAND, "a", UUID.randomUUID())).isEmpty();
        verify(matchingService, never()).match(anyString(), any());
    }

    @Test
    void blankContent_returnsEmpty() {
        var matchingService = mock(GovernanceActMatchingService.class);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        assertThat(detector.detect("   ", MessageType.COMMAND, "a", UUID.randomUUID())).isEmpty();
        verify(matchingService, never()).match(anyString(), any());
    }

    @Test
    void implicitCommitment_withoutCommitmentRecord_producesGapAdvisory() {
        var matchingService = mock(GovernanceActMatchingService.class);
        when(matchingService.match(anyString(), any())).thenReturn(
                new GovernanceActMatch.Matched("governance:implicit", "implicit_commitment",
                        Map.of("action", "handle the deployment"), 1.0));
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor(anyString(), any(UUID.class)))
                .thenReturn(List.of());
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        var advisories = detector.detect("I'll handle the deployment",
                MessageType.STATUS, "agent-alpha", UUID.randomUUID());

        assertThat(advisories).hasSize(2);
        assertThat(advisories.get(0).evidence()).containsEntry("template_name", "implicit_commitment");
        assertThat(advisories.get(1).evidence()).containsEntry("gap", "implicit_commitment_without_record");
        assertThat(advisories.get(1).suggestedAction()).isEqualTo(SuggestedAction.INVESTIGATE);
    }

    @Test
    void implicitCommitment_withCommitmentRecord_noGapAdvisory() {
        var channelId = UUID.randomUUID();
        var matchingService = mock(GovernanceActMatchingService.class);
        when(matchingService.match(anyString(), any())).thenReturn(
                new GovernanceActMatch.Matched("governance:implicit", "implicit_commitment",
                        Map.of("action", "handle the deployment"), 1.0));
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor("agent-alpha", channelId))
                .thenReturn(List.of(Commitment.builder()
                        .id(UUID.randomUUID()).correlationId("corr-1")
                        .channelId(channelId).messageType(MessageType.COMMAND)
                        .requester("someone").obligor("agent-alpha")
                        .state(CommitmentState.OPEN).build()));
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        var advisories = detector.detect("I'll handle the deployment",
                MessageType.STATUS, "agent-alpha", channelId);

        assertThat(advisories).hasSize(1);
        assertThat(advisories.get(0).evidence()).containsEntry("template_name", "implicit_commitment");
    }

    @Test
    void nonImplicit_noGapCheck() {
        var matchingService = mock(GovernanceActMatchingService.class);
        when(matchingService.match(anyString(), any())).thenReturn(
                new GovernanceActMatch.Matched("governance:task", "assignment",
                        Map.of("task", "bug-fix", "assignee", "alpha"), 1.0));
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        var advisories = detector.detect("assigning bug-fix to alpha",
                MessageType.COMMAND, "lead", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        verify(commitmentReader, never()).findOpenByObligor(anyString(), any(UUID.class));
    }
}
