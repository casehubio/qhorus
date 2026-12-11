package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.IntentNormaliser;
import io.casehub.platform.api.nlp.IntentResolution;
import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.Severity;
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
}
