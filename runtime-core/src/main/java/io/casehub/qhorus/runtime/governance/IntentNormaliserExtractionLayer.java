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

    public IntentNormaliserExtractionLayer(IntentNormaliser normaliser,
                                           GovernanceActCatalogue catalogue) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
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

        for (String namespace : namespaces) {
            IntentResolution resolution = normaliser.resolve(content, namespace);
            if (resolution instanceof IntentResolution.Resolved resolved) {
                advisories.add(toAdvisory(resolved, namespace));
            }
        }

        return advisories;
    }

    private DispatchAdvisory toAdvisory(IntentResolution.Resolved resolved, String namespace) {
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
}
