package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.IntentNormaliser;
import io.casehub.platform.api.nlp.IntentResolution;
import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IntentNormaliserExtractionLayerTest {

    @Test
    void resolvedIntentProducesAdvisory() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Resolved(
                        new AtomicIntent("approval", ns, Set.of("approver")),
                        ConfidenceScore.of(0.96),
                        Map.of("approver", "alice"));

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "I approve this review", MessageType.RESPONSE, "alice", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        DispatchAdvisory advisory = advisories.get(0);
        assertThat(advisory.source()).isEqualTo("governance:intent-normaliser");
        assertThat(advisory.severity()).isEqualTo(Severity.ADVISORY);
        assertThat(advisory.evidence()).containsKey("template_name");
        assertThat(advisory.evidence()).containsKey("template_namespace");
        assertThat(advisory.evidence()).containsKey("template_score");
    }

    @Test
    void unresolvedProducesNoAdvisory() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Unresolved(text);

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "hello world", MessageType.COMMAND, "bob", UUID.randomUUID());

        assertThat(advisories).isEmpty();
    }

    @Test
    void outOfScopeProducesNoAdvisory() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.OutOfScope(text, "not relevant");

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "tell me a joke", MessageType.STATUS, "charlie", UUID.randomUUID());

        assertThat(advisories).isEmpty();
    }

    @Test
    void advisoryContainsConfidenceBand() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Resolved(
                        new AtomicIntent("assignment", ns, Set.of()),
                        ConfidenceScore.of(0.88),
                        Map.of());

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "I assign this to Bob", MessageType.COMMAND, "alice", UUID.randomUUID());

        assertThat(advisories).isNotEmpty();
        assertThat(advisories.get(0).evidence()).containsEntry("confidence_band", "CONFIRM");
    }

    @Test
    void ambiguousResolutionProducesWarningAdvisory() {
        var candidate1 = new IntentResolution.Resolved(
                new AtomicIntent("approval", "governance:review", Set.of()),
                ConfidenceScore.of(0.75), Map.of());
        var candidate2 = new IntentResolution.Resolved(
                new AtomicIntent("completion_report", "governance:task", Set.of()),
                ConfidenceScore.of(0.72), Map.of());

        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Ambiguous(List.of(candidate1, candidate2));

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "that looks good", MessageType.RESPONSE, "alice", UUID.randomUUID());

        assertThat(advisories).isNotEmpty();
        DispatchAdvisory advisory = advisories.get(0);
        assertThat(advisory.severity()).isEqualTo(Severity.WARNING);
        assertThat(advisory.suggestedAction()).isEqualTo(SuggestedAction.INVESTIGATE);
        assertThat(advisory.evidence()).containsEntry("candidate_count", 2);
    }

    @Test
    void missingParametersProduceWarning() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Resolved(
                        new AtomicIntent("assignment", ns, Set.of("assignee", "task")),
                        ConfidenceScore.of(0.95),
                        Map.of("assignee", "bob"));

        var catalogue = singleNamespaceCatalogue("governance:task");
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "assign this to Bob", MessageType.COMMAND, "alice", UUID.randomUUID());

        assertThat(advisories).hasSize(2);
        DispatchAdvisory resolved = advisories.get(0);
        assertThat(resolved.severity()).isEqualTo(Severity.ADVISORY);

        DispatchAdvisory paramWarning = advisories.get(1);
        assertThat(paramWarning.severity()).isEqualTo(Severity.WARNING);
        assertThat(paramWarning.evidence()).containsEntry("missing_parameters", "task");
    }

    @Test
    void completeParametersProduceNoWarning() {
        IntentNormaliser normaliser = (text, ns) ->
                new IntentResolution.Resolved(
                        new AtomicIntent("assignment", ns, Set.of("assignee")),
                        ConfidenceScore.of(0.95),
                        Map.of("assignee", "bob"));

        var catalogue = singleNamespaceCatalogue("governance:task");
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        List<DispatchAdvisory> advisories = layer.extract(
                "assign this to Bob", MessageType.COMMAND, "alice", UUID.randomUUID());

        assertThat(advisories).hasSize(1);
        assertThat(advisories.get(0).severity()).isEqualTo(Severity.ADVISORY);
    }

    @Test
    void blankContentReturnsEmpty() {
        IntentNormaliser normaliser = (text, ns) -> {
            throw new AssertionError("should not be called");
        };

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        var layer = new IntentNormaliserExtractionLayer(normaliser, catalogue);

        assertThat(layer.extract("", MessageType.COMMAND, "alice", UUID.randomUUID())).isEmpty();
        assertThat(layer.extract(null, MessageType.COMMAND, "alice", UUID.randomUUID())).isEmpty();
    }

    private static GovernanceActCatalogue singleNamespaceCatalogue(String namespace) {
        var template = new GovernanceActTemplate(namespace, "test-act",
                List.of(), List.of(MessageType.COMMAND, MessageType.RESPONSE, MessageType.STATUS));
        return new DefaultGovernanceActCatalogue(List.of(template));
    }
}
