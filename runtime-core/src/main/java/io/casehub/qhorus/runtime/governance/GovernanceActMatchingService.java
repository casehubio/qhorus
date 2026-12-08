package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.TextNormaliser;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateMatch;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.UnifiedTemplateRegistry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class GovernanceActMatchingService {

    private final UnifiedTemplateRegistry registry;
    private final GovernanceActCatalogue catalogue;
    private final TextNormaliser normaliser;

    public GovernanceActMatchingService(UnifiedTemplateRegistry registry,
                                        GovernanceActCatalogue catalogue,
                                        TextNormaliser normaliser) {
        this.registry = registry;
        this.catalogue = catalogue;
        this.normaliser = normaliser;
    }

    public GovernanceActMatchingService(UnifiedTemplateRegistry registry,
                                        GovernanceActCatalogue catalogue) {
        this(registry, catalogue, null);
    }

    public GovernanceActMatch match(String content, MessageType messageType) {
        if (content == null || content.isBlank()) {
            return new GovernanceActMatch.Unmatched();
        }

        String normalisedContent = normaliser != null
                ? normaliser.normalise(content).canonical()
                : content;

        Set<String> namespacesToSearch = resolveNamespaces(messageType);
        if (namespacesToSearch.isEmpty()) {
            return new GovernanceActMatch.Unmatched();
        }

        GovernanceActMatch.NearMiss bestNearMiss = null;

        for (String namespace : namespacesToSearch) {
            if (!registry.namespaces().contains(namespace)) {
                continue;
            }
            TemplateMatch result = registry.match(namespace, normalisedContent);

            if (result instanceof TemplateMatch.Matched matched) {
                if (appliesToType(matched.namespace(), matched.templateName(), messageType)) {
                    return new GovernanceActMatch.Matched(
                            matched.namespace(), matched.templateName(),
                            matched.fields(), ConfidenceScore.of(matched.score()));
                }
            }
            if (result instanceof TemplateMatch.NearMiss nearMiss
                    && bestNearMiss == null) {
                bestNearMiss = new GovernanceActMatch.NearMiss(
                        nearMiss.namespace(), nearMiss.suggestedTemplate(),
                        nearMiss.suggestedFormat());
            }
        }

        if (bestNearMiss != null) {
            return bestNearMiss;
        }
        return new GovernanceActMatch.Unmatched();
    }

    private boolean appliesToType(String namespace, String templateName,
                                   MessageType messageType) {
        return catalogue.findByQualifiedName(namespace + ":" + templateName)
                .map(t -> t.applicableTypes().isEmpty()
                        || t.applicableTypes().contains(messageType))
                .orElse(true);
    }

    public Set<String> resolveNamespaces(MessageType messageType) {
        Set<String> namespaces = new HashSet<>();

        List<GovernanceActTemplate> byType =
                catalogue.findByApplicableType(messageType);
        for (GovernanceActTemplate t : byType) {
            namespaces.add(t.namespace());
        }

        for (GovernanceActTemplate t : catalogue.all()) {
            if (t.applicableTypes().isEmpty()) {
                namespaces.add(t.namespace());
            }
        }

        return namespaces;
    }

    public static TemplateNamespace normalisePatterns(TemplateNamespace ns, TextNormaliser normaliser) {
        Map<String, TemplateDefinition> normalisedTemplates = new LinkedHashMap<>();
        for (var entry : ns.templates().entrySet()) {
            TemplateDefinition def = entry.getValue();
            List<String> normalisedPatterns = new ArrayList<>(def.patterns().size());
            for (String pattern : def.patterns()) {
                normalisedPatterns.add(normaliser.normalise(pattern).canonical());
            }
            normalisedTemplates.put(entry.getKey(),
                    new TemplateDefinition(def.name(), normalisedPatterns, def.variables(), def.messageFormat()));
        }
        return new TemplateNamespace(ns.name(), normalisedTemplates, ns.language(), ns.version(), ns.config());
    }

}
