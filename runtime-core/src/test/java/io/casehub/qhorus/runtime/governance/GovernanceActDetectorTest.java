package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.IntentNormaliser;
import io.casehub.platform.api.nlp.IntentResolution;
import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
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

    private GovernanceActDetector detectorWithCorpusAndIntent(IntentNormaliser intentNormaliser) {
        var registry = new InMemoryTemplateRegistry();
        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                                       .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            registry.register(CorpusLoader.loadNamespace(is));
        }
        var catalogue        = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var matchingService  = new GovernanceActMatchingService(registry, catalogue);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor(anyString(), any(UUID.class)))
                .thenReturn(List.of());
        var intentLayer = new IntentNormaliserExtractionLayer(intentNormaliser, catalogue);
        return new GovernanceActDetector(matchingService, commitmentReader, objectMapper, intentLayer);
    }

    private GovernanceActDetector detectorWithCorpusIntentAndFeedback(
            IntentNormaliser intentNormaliser,
            GovernanceFeedbackAdapter feedbackAdapter) {
        var registry = new InMemoryTemplateRegistry();
        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                                       .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            registry.register(CorpusLoader.loadNamespace(is));
        }
        var catalogue        = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var matchingService  = new GovernanceActMatchingService(registry, catalogue);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor(anyString(), any(UUID.class)))
                .thenReturn(List.of());
        var intentLayer = intentNormaliser != null
                          ? new IntentNormaliserExtractionLayer(intentNormaliser, catalogue) : null;
        return new GovernanceActDetector(matchingService, commitmentReader, objectMapper,
                                         intentLayer, feedbackAdapter);
    }

    private GovernanceActDetector detectorWithCorpusIntentFeedbackAndSession(
            IntentNormaliser intentNormaliser,
            GovernanceFeedbackAdapter feedbackAdapter,
            GovernanceSessionReporter sessionReporter) {
        var registry = new InMemoryTemplateRegistry();
        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                                       .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            registry.register(CorpusLoader.loadNamespace(is));
        }
        var catalogue        = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var matchingService  = new GovernanceActMatchingService(registry, catalogue);
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        when(commitmentReader.findOpenByObligor(anyString(), any(UUID.class)))
                .thenReturn(List.of());
        var intentLayer = intentNormaliser != null
                          ? new IntentNormaliserExtractionLayer(intentNormaliser, catalogue) : null;
        return new GovernanceActDetector(matchingService, commitmentReader, objectMapper,
                                         intentLayer, feedbackAdapter, sessionReporter);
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
    void unmatched_producesSentinelAdvisory() {
        var detector = detectorWithCorpus();

        var advisories = detector.detect("The weather is nice today",
                                         MessageType.COMMAND, "agent-a", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        var advisory = advisories.get(0);
        assertThat(advisory.source()).isEqualTo("governance:detect");
        assertThat(advisory.severity()).isEqualTo(Severity.ADVISORY);
        assertThat(advisory.evidence()).containsEntry("template_namespace", "governance:unmatched");
        assertThat(advisory.evidence()).containsEntry("template_name", "unmatched");
        assertThat(advisory.evidence()).containsEntry("template_score", 0.0);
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
                        Map.of("action", "handle the deployment"), ConfidenceScore.of(1.0)));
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
                        Map.of("action", "handle the deployment"), ConfidenceScore.of(1.0)));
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
                        Map.of("task", "bug-fix", "assignee", "alpha"), ConfidenceScore.of(1.0)));
        var commitmentReader = mock(io.casehub.qhorus.api.store.CommitmentReader.class);
        var detector = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);

        var advisories = detector.detect("assigning bug-fix to alpha",
                MessageType.COMMAND, "lead", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        verify(commitmentReader, never()).findOpenByObligor(anyString(), any(UUID.class));
    }

    @Test
    void structured_producesAdvisoryWithScore1() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment",
                Map.of("task", "bug-123", "assignee", "agent-alpha"));
        var enabledLayers = java.util.Set.of(
                io.casehub.qhorus.api.governance.GovernanceExtractionLayer.MCP_STRUCTURED);

        var advisories = detector.detect(
                "assigning bug-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, enabledLayers);

        var structuredAdvisory = advisories.stream()
                                           .filter(a -> "governance:structured".equals(a.source()))
                                           .findFirst();
        assertThat(structuredAdvisory).isPresent();
        assertThat(structuredAdvisory.get().evidence().get("template_score")).isEqualTo(1.0);
        assertThat(structuredAdvisory.get().evidence().get("template_name")).isEqualTo("assignment");
        assertThat(structuredAdvisory.get().evidence().get("template_namespace")).isEqualTo("governance:task");
    }

    @Test
    void structured_ignoredWhenLayerNotEnabled() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment", Map.of());

        var advisories = detector.detect(
                "assigning bug-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, java.util.Set.of());

        assertThat(advisories.stream()
                             .filter(a -> "governance:structured".equals(a.source()))
                             .findFirst()).isEmpty();
    }

    @Test
    void mismatch_warningWhenTemplatesDiffer() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:review", "review_request", Map.of());
        var enabledLayers = java.util.Set.of(
                io.casehub.qhorus.api.governance.GovernanceExtractionLayer.MCP_STRUCTURED);

        var advisories = detector.detect(
                "assigning bug-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, enabledLayers);

        var mismatch = advisories.stream()
                                 .filter(a -> "governance:mismatch".equals(a.source()))
                                 .findFirst();
        assertThat(mismatch).isPresent();
        assertThat(mismatch.get().severity()).isEqualTo(Severity.WARNING);
        assertThat(mismatch.get().evidence()).containsKey("nlp_template");
        assertThat(mismatch.get().evidence()).containsKey("structured_template");
    }

    @Test
    void noMismatch_whenTemplatesMatch() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment",
                Map.of("task", "security-audit", "assignee", "agent-alpha"));
        var enabledLayers = java.util.Set.of(
                io.casehub.qhorus.api.governance.GovernanceExtractionLayer.MCP_STRUCTURED);

        var advisories = detector.detect(
                "assigning security-audit to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:mismatch".equals(a.source()))
                             .findFirst()).isEmpty();
        assertThat(advisories.stream()
                             .filter(a -> "governance:structured".equals(a.source()))
                             .findFirst()).isPresent();
        assertThat(advisories.stream()
                             .filter(a -> "governance:detect".equals(a.source()))
                             .findFirst()).isPresent();
    }

    @Test
    void structured_standsAlone_whenNlpUnmatched() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment",
                Map.of("task", "x", "assignee", "y"));
        var enabledLayers = java.util.Set.of(
                io.casehub.qhorus.api.governance.GovernanceExtractionLayer.MCP_STRUCTURED);

        var advisories = detector.detect(
                "processing step 3 of 5",
                MessageType.STATUS, "agent-tester", UUID.randomUUID(),
                structured, enabledLayers);

        assertThat(advisories).hasSize(2);
        assertThat(advisories.get(0).source()).isEqualTo("governance:structured");
        assertThat(advisories.get(1).evidence()).containsEntry("template_namespace", "governance:unmatched");
    }

    @Test
    void existingDetect_delegatesToExtended() {
        var detector = detectorWithCorpus();
        var advisories = detector.detect(
                "assigning security-audit to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID());
        assertThat(advisories).isNotEmpty();
        assertThat(advisories.get(0).source()).isEqualTo("governance:detect");
    }

    @Test
    void corpusMatch_upgradesSourceAndScore() {
        var detector      = detectorWithCorpus();
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.CORPUS_MATCH);

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories).isNotEmpty();
        var advisory = advisories.stream()
                                 .filter(a -> a.evidence().containsKey("template_name"))
                                 .findFirst();
        assertThat(advisory).isPresent();
        assertThat(advisory.get().source()).isEqualTo("governance:corpus");
        assertThat(advisory.get().evidence().get("template_score")).isEqualTo(1.0);
        assertThat(advisory.get().evidence()).containsEntry("template_name", "assignment");
    }

    @Test
    void corpusMatch_notEnabled_usesDetectSource() {
        var detector = detectorWithCorpus();

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, java.util.Set.of());

        assertThat(advisories).isNotEmpty();
        var advisory = advisories.stream()
                                 .filter(a -> a.evidence().containsKey("template_name"))
                                 .findFirst();
        assertThat(advisory).isPresent();
        assertThat(advisory.get().source()).isEqualTo("governance:detect");
    }

    @Test
    void corpusMatch_withStructured_bothPresent() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment",
                Map.of("task", "bug-123", "assignee", "agent-alpha"));
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.MCP_STRUCTURED,
                GovernanceExtractionLayer.CORPUS_MATCH);

        var advisories = detector.detect(
                "assigning bug-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, enabledLayers);

        var sources = advisories.stream().map(a -> a.source()).toList();
        assertThat(sources).contains("governance:structured", "governance:corpus");
        assertThat(sources).doesNotContain("governance:detect");
    }

    @Test
    void corpusMatch_withStructured_mismatchDetected() {
        var detector = detectorWithCorpus();
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:review", "review_request", Map.of());
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.MCP_STRUCTURED,
                GovernanceExtractionLayer.CORPUS_MATCH);

        var advisories = detector.detect(
                "assigning bug-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                structured, enabledLayers);

        assertThat(advisories.stream().filter(a -> "governance:mismatch".equals(a.source()))
                             .findFirst()).isPresent();
    }

    @Test
    void nlpAudit_noEffect() {
        var detector      = detectorWithCorpus();
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories).isNotEmpty();
        var advisory = advisories.stream()
                                 .filter(a -> a.evidence().containsKey("template_name"))
                                 .findFirst();
        assertThat(advisory).isPresent();
        assertThat(advisory.get().source()).isEqualTo("governance:detect");
    }

    @Test
    void intentLayer_skippedWhenNlpAuditNotEnabled() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Resolved(
                                                      new AtomicIntent("approval", ns, java.util.Set.of()),
                                                      ConfidenceScore.of(0.96),
                                                      Map.of());
        var detector      = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.CORPUS_MATCH);

        var advisories = detector.detect(
                "I approve this review", MessageType.RESPONSE, "alice", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:intent-normaliser".equals(a.source()))
                             .toList()).isEmpty();
    }

    @Test
    void intentLayer_firesWhenNlpAuditEnabled() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Resolved(
                                                      new AtomicIntent("approval", ns, java.util.Set.of()),
                                                      ConfidenceScore.of(0.96),
                                                      Map.of());
        var detector      = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "I approve this review", MessageType.RESPONSE, "alice", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:intent-normaliser".equals(a.source()))
                             .toList()).isNotEmpty();
    }

    @Test
    void intentCorpusMismatch_warningWhenTemplateNamesDiffer() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Resolved(
                                                      new AtomicIntent("review_request", ns, java.util.Set.of()),
                                                      ConfidenceScore.of(0.92),
                                                      Map.of());
        var detector = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, enabledLayers);

        var mismatch = advisories.stream()
                                 .filter(a -> "governance:intent-corpus-mismatch".equals(a.source()))
                                 .findFirst();
        assertThat(mismatch).isPresent();
        assertThat(mismatch.get().severity()).isEqualTo(Severity.WARNING);
        assertThat(mismatch.get().suggestedAction()).isEqualTo(SuggestedAction.INVESTIGATE);
        assertThat(mismatch.get().evidence()).containsKey("corpus_template");
        assertThat(mismatch.get().evidence()).containsKey("intent_template");
    }

    @Test
    void noIntentCorpusMismatch_whenBothAgree() {
        IntentNormaliser normaliser = (text, ns) -> {
            if ("governance:task".equals(ns)) {
                return new IntentResolution.Resolved(
                        new AtomicIntent("assignment", ns, java.util.Set.of()),
                        ConfidenceScore.of(0.95),
                        Map.of());
            }
            return new IntentResolution.Unresolved(text);
        };
        var detector = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:intent-corpus-mismatch".equals(a.source()))
                             .toList()).isEmpty();
    }

    @Test
    void noIntentCorpusMismatch_whenCorpusUnmatched() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Resolved(
                                                      new AtomicIntent("approval", ns, java.util.Set.of()),
                                                      ConfidenceScore.of(0.90),
                                                      Map.of());
        var detector = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "The weather is nice today",
                MessageType.COMMAND, "agent-a", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:intent-corpus-mismatch".equals(a.source()))
                             .toList()).isEmpty();
    }

    @Test
    void noIntentCorpusMismatch_whenIntentUnresolved() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Unresolved(text);
        var detector = detectorWithCorpusAndIntent(normaliser);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        var advisories = detector.detect(
                "assigning bug-fix-123 to agent-alpha",
                MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                null, enabledLayers);

        assertThat(advisories.stream()
                             .filter(a -> "governance:intent-corpus-mismatch".equals(a.source()))
                             .toList()).isEmpty();
    }

    @Test
    void corpusMatch_feedsBackWhenIntentLayerMissed() {
        IntentNormaliser normaliser = (text, ns) -> new IntentResolution.Unresolved(text);

        var confirmed     = new java.util.concurrent.atomic.AtomicReference<IntentResolution.Resolved>();
        var confirmedText = new java.util.concurrent.atomic.AtomicReference<String>();
        io.casehub.platform.api.nlp.IntentFeedback feedback = (resolved, text) -> {
            confirmed.set(resolved);
            confirmedText.set(text);
        };

        var intentRegistry = new StubIntentRegistry();
        intentRegistry.register(new AtomicIntent("assignment", "governance:task",
                                                 java.util.Set.of("task", "assignee")));
        var feedbackAdapter = new GovernanceFeedbackAdapter(intentRegistry, feedback);

        var detector = detectorWithCorpusIntentAndFeedback(normaliser, feedbackAdapter);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        detector.detect("assigning bug-fix-123 to agent-alpha",
                        MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                        null, enabledLayers);

        assertThat(confirmed.get()).isNotNull();
        assertThat(confirmed.get().intent().name()).isEqualTo("assignment");
        assertThat(confirmedText.get()).isEqualTo("assigning bug-fix-123 to agent-alpha");
    }

    @Test
    void corpusMatch_noFeedbackWhenIntentAlsoResolved() {
        IntentNormaliser normaliser = (text, ns) -> {
            if ("governance:task".equals(ns)) {
                return new IntentResolution.Resolved(
                        new AtomicIntent("assignment", ns, java.util.Set.of()),
                        ConfidenceScore.of(0.95), Map.of());
            }
            return new IntentResolution.Unresolved(text);
        };

        var                                        confirmed = new java.util.concurrent.atomic.AtomicReference<IntentResolution.Resolved>();
        io.casehub.platform.api.nlp.IntentFeedback feedback  = (resolved, text) -> confirmed.set(resolved);

        var intentRegistry = new StubIntentRegistry();
        intentRegistry.register(new AtomicIntent("assignment", "governance:task", java.util.Set.of()));
        var feedbackAdapter = new GovernanceFeedbackAdapter(intentRegistry, feedback);

        var detector = detectorWithCorpusIntentAndFeedback(normaliser, feedbackAdapter);
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.NLP_AUDIT);

        detector.detect("assigning bug-fix-123 to agent-alpha",
                        MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                        null, enabledLayers);

        assertThat(confirmed.get()).isNull();
    }

    @Test
    void structuredDeclaration_feedsBack() {
        var confirmed     = new java.util.concurrent.atomic.AtomicReference<IntentResolution.Resolved>();
        var confirmedText = new java.util.concurrent.atomic.AtomicReference<String>();
        io.casehub.platform.api.nlp.IntentFeedback feedback = (resolved, text) -> {
            confirmed.set(resolved);
            confirmedText.set(text);
        };

        var intentRegistry = new StubIntentRegistry();
        intentRegistry.register(new AtomicIntent("assignment", "governance:task",
                                                 java.util.Set.of("task", "assignee")));
        var feedbackAdapter = new GovernanceFeedbackAdapter(intentRegistry, feedback);

        var detector = detectorWithCorpusIntentAndFeedback(null, feedbackAdapter);
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:task", "assignment",
                Map.of("task", "bug-123", "assignee", "agent-alpha"));
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);

        detector.detect("handle the bug-123 thing",
                        MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                        structured, enabledLayers);

        assertThat(confirmed.get()).isNotNull();
        assertThat(confirmed.get().intent().name()).isEqualTo("assignment");
        assertThat(confirmedText.get()).isEqualTo("handle the bug-123 thing");
    }

    @Test
    void multiActDetection_reportsSession() {
        IntentNormaliser normaliser = (text, ns) ->
                                              new IntentResolution.Resolved(
                                                      new AtomicIntent("review_request", ns, java.util.Set.of()),
                                                      ConfidenceScore.of(0.92), Map.of());

        var reportedSteps = new java.util.concurrent.atomic.AtomicReference<java.util.List<io.casehub.platform.api.nlp.ResolvedStep>>();
        io.casehub.platform.api.nlp.IntentSessionReporter sessionReporter =
                (namespace, steps, mode) -> reportedSteps.set(steps);
        var governanceSessionReporter = new GovernanceSessionReporter(sessionReporter);

        var detector = detectorWithCorpusIntentFeedbackAndSession(normaliser, null, governanceSessionReporter);
        var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
                "governance:review", "approval", Map.of("approver", "alice"));
        var enabledLayers = java.util.Set.of(
                GovernanceExtractionLayer.CORPUS_MATCH,
                GovernanceExtractionLayer.MCP_STRUCTURED,
                GovernanceExtractionLayer.NLP_AUDIT);

        detector.detect("assigning bug-fix-123 to agent-alpha",
                        MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                        structured, enabledLayers);

        assertThat(reportedSteps.get()).isNotNull();
        assertThat(reportedSteps.get().size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void singleActDetection_noSessionReport() {
        var reportedSteps = new java.util.concurrent.atomic.AtomicReference<java.util.List<io.casehub.platform.api.nlp.ResolvedStep>>();
        io.casehub.platform.api.nlp.IntentSessionReporter sessionReporter =
                (namespace, steps, mode) -> reportedSteps.set(steps);
        var governanceSessionReporter = new GovernanceSessionReporter(sessionReporter);

        var detector      = detectorWithCorpusIntentFeedbackAndSession(null, null, governanceSessionReporter);
        var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.CORPUS_MATCH);

        detector.detect("assigning bug-fix-123 to agent-alpha",
                        MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
                        null, enabledLayers);

        assertThat(reportedSteps.get()).isNull();
    }


    private static class StubIntentRegistry implements io.casehub.platform.api.nlp.IntentRegistry {
        private final java.util.concurrent.ConcurrentHashMap<String, AtomicIntent> intents = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public void register(AtomicIntent intent) {
            intents.put(intent.namespace() + ":" + intent.name(), intent);
        }

        @Override
        public java.util.Optional<AtomicIntent> resolve(String name, String namespace) {
            return java.util.Optional.ofNullable(intents.get(namespace + ":" + name));
        }

        @Override
        public java.util.Set<AtomicIntent> allIntents(String namespace) {
            return java.util.Set.of();
        }
    }
}
