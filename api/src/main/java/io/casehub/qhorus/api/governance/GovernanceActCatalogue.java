package io.casehub.qhorus.api.governance;

import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Optional;

public interface GovernanceActCatalogue {

    Optional<GovernanceActTemplate> findByQualifiedName(String qualifiedName);

    List<GovernanceActTemplate> findByNamespace(String namespace);

    List<GovernanceActTemplate> findByApplicableType(MessageType type);

    List<GovernanceActTemplate> all();

    void register(GovernanceActTemplate template);

    boolean deregister(String qualifiedName);
}
