package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.template.registry.TemplateMatch;
import io.casehub.template.registry.UnifiedTemplateRegistry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GovernanceActMatchingService {

    private final UnifiedTemplateRegistry registry;
    private final GovernanceActCatalogue catalogue;

    public GovernanceActMatchingService(UnifiedTemplateRegistry registry,
                                        GovernanceActCatalogue catalogue) {
        this.registry = registry;
        this.catalogue = catalogue;
    }

    public GovernanceActMatch match(String content, MessageType messageType) {
        if (content == null || content.isBlank()) {
            return new GovernanceActMatch.Unmatched();
        }

        Set<String> namespacesToSearch = resolveNamespaces(messageType);
        if (namespacesToSearch.isEmpty()) {
            return new GovernanceActMatch.Unmatched();
        }

        GovernanceActMatch.NearMiss bestNearMiss = null;

        for (String namespace : namespacesToSearch) {
            if (!registry.namespaces().contains(namespace)) {
                continue;
            }
            TemplateMatch result = registry.match(namespace, content);

            if (result instanceof TemplateMatch.Matched matched) {
                if (appliesToType(matched.namespace(), matched.templateName(), messageType)) {
                    return new GovernanceActMatch.Matched(
                            matched.namespace(), matched.templateName(),
                            matched.fields(), matched.score());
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
}
