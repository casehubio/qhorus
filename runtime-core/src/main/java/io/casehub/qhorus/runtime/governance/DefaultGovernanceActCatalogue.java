package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class DefaultGovernanceActCatalogue implements GovernanceActCatalogue {

    private final ConcurrentHashMap<String, GovernanceActTemplate> registry = new ConcurrentHashMap<>();
    private final Set<String> builtInNames;

    public DefaultGovernanceActCatalogue(List<GovernanceActTemplate> builtIns) {
        builtInNames = builtIns.stream()
                .map(GovernanceActTemplate::qualifiedName)
                .collect(Collectors.toUnmodifiableSet());
        for (var t : builtIns) {
            registry.put(t.qualifiedName(), t);
        }
    }

    @Override
    public Optional<GovernanceActTemplate> findByQualifiedName(String qualifiedName) {
        return Optional.ofNullable(registry.get(qualifiedName));
    }

    @Override
    public List<GovernanceActTemplate> findByNamespace(String namespace) {
        return registry.values().stream()
                .filter(t -> t.namespace().equals(namespace))
                .toList();
    }

    @Override
    public List<GovernanceActTemplate> findByApplicableType(MessageType type) {
        return registry.values().stream()
                .filter(t -> t.applicableTypes().contains(type))
                .toList();
    }

    @Override
    public List<GovernanceActTemplate> all() {
        return List.copyOf(registry.values());
    }

    @Override
    public void register(GovernanceActTemplate template) {
        if (registry.putIfAbsent(template.qualifiedName(), template) != null) {
            throw new IllegalArgumentException(
                    "Template already registered: " + template.qualifiedName());
        }
    }

    @Override
    public boolean deregister(String qualifiedName) {
        if (builtInNames.contains(qualifiedName)) {
            throw new IllegalStateException(
                    "Cannot deregister built-in template: " + qualifiedName);
        }
        return registry.remove(qualifiedName) != null;
    }
}
