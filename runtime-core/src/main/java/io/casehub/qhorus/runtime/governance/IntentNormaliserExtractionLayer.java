package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.IntentNormaliser;
import io.casehub.platform.api.nlp.IntentResolution;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public class IntentNormaliserExtractionLayer {

    private static final String SOURCE = "governance:intent-normaliser";

    private final IntentNormaliser normaliser;
    private final GovernanceActCatalogue catalogue;
    private final GovernanceSessionReporter sessionReporter;

    public IntentNormaliserExtractionLayer(IntentNormaliser normaliser,
                                           GovernanceActCatalogue catalogue) {
        this(normaliser, catalogue, null);
    }

    public IntentNormaliserExtractionLayer(IntentNormaliser normaliser,
                                           GovernanceActCatalogue catalogue,
                                           GovernanceSessionReporter sessionReporter) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        this.sessionReporter = sessionReporter;
    }

    public List<DispatchAdvisory> extract(String content, MessageType type,
                                           String sender, UUID channelId) {
        if (content == null || content.isBlank()) {
            return List.of();
        }

        List<String> namespaces = catalogue.findByApplicableType(type).stream()
                .map(GovernanceActTemplate::namespace)
                .distinct()
                .toList();

        List<DispatchAdvisory> advisories = new ArrayList<>();
        List<IntentResolution.Resolved> resolvedIntents = new ArrayList<>();

        for (String namespace : namespaces) {
            IntentResolution resolution = normaliser.resolve(content, namespace);
            switch (resolution) {
                case IntentResolution.Resolved resolved -> {
                    advisories.add(toResolvedAdvisory(resolved, namespace));
                    checkParameterCompleteness(resolved, namespace, advisories);
                    resolvedIntents.add(resolved);
                }
                case IntentResolution.Ambiguous ambiguous ->
                    advisories.add(toAmbiguityAdvisory(ambiguous, namespace));
                case IntentResolution.Unresolved u -> {}
                case IntentResolution.OutOfScope o -> {}
                case IntentResolution.Composed composed -> {
                    for (var clause : composed.clauses()) {
                        if (clause.resolution() instanceof IntentResolution.Resolved r) {
                            advisories.add(toResolvedAdvisory(r, namespace));
                            checkParameterCompleteness(r, namespace, advisories);
                            resolvedIntents.add(r);
                        } else if (clause.resolution() instanceof IntentResolution.Ambiguous a) {
                            advisories.add(toAmbiguityAdvisory(a, namespace));
                        }
                    }
                }
            }
        }

        if (sessionReporter != null && resolvedIntents.size() >= 2) {
            sessionReporter.reportIfMultiIntent("governance", content, resolvedIntents);
        }

        return advisories;
    }

    private DispatchAdvisory toResolvedAdvisory(IntentResolution.Resolved resolved, String namespace) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("template_namespace", namespace);
        evidence.put("template_name", resolved.intent().name());
        if (!resolved.extractedFields().isEmpty()) {
            evidence.put("template_fields", resolved.extractedFields().entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
                    .collect(Collectors.joining(",", "{", "}")));
        }
        evidence.put("template_score", resolved.confidence().score());
        evidence.put("confidence_band", resolved.confidence().band().name());

        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Intent-normaliser governance act: " + namespace + ":" + resolved.intent().name(),
                evidence, SuggestedAction.LOG);
    }

    private DispatchAdvisory toAmbiguityAdvisory(IntentResolution.Ambiguous ambiguous, String namespace) {
        String candidates = ambiguous.candidates().stream()
                .map(r -> r.intent().name() + " (" + String.format("%.2f", r.confidence().score()) + ")")
                .collect(Collectors.joining(", "));

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("template_namespace", namespace);
        evidence.put("candidate_count", ambiguous.candidates().size());
        evidence.put("candidates", candidates);

        return new DispatchAdvisory(SOURCE, Severity.WARNING,
                "Ambiguous intent resolution in " + namespace + ": " + candidates,
                evidence, SuggestedAction.INVESTIGATE);
    }

    private void checkParameterCompleteness(IntentResolution.Resolved resolved, String namespace,
                                             List<DispatchAdvisory> advisories) {
        var requiredParams = resolved.intent().parameters();
        if (requiredParams.isEmpty()) {
            return;
        }
        var extractedKeys = resolved.extractedFields().keySet();
        var missing = requiredParams.stream()
                .filter(p -> !extractedKeys.contains(p))
                .toList();
        if (!missing.isEmpty()) {
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("template_namespace", namespace);
            evidence.put("template_name", resolved.intent().name());
            evidence.put("missing_parameters", String.join(", ", missing));
            evidence.put("template_score", resolved.confidence().score());

            advisories.add(new DispatchAdvisory(SOURCE, Severity.WARNING,
                    "Incomplete parameters for " + namespace + ":" + resolved.intent().name()
                            + " — missing: " + String.join(", ", missing),
                    evidence, SuggestedAction.INVESTIGATE));
        }
    }
}
