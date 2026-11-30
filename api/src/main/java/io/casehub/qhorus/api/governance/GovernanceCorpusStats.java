package io.casehub.qhorus.api.governance;

import java.util.List;
import java.util.Objects;

public record GovernanceCorpusStats(
        int namespaceCount,
        int templateCount,
        int patternCount,
        List<GovernanceNamespaceInfo> namespaces) {

    public GovernanceCorpusStats {
        Objects.requireNonNull(namespaces);
        namespaces = List.copyOf(namespaces);
    }
}
