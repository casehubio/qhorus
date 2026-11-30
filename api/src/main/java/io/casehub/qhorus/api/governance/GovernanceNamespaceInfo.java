package io.casehub.qhorus.api.governance;

import java.util.Objects;

public record GovernanceNamespaceInfo(String namespace, int templateCount) {
    public GovernanceNamespaceInfo {
        Objects.requireNonNull(namespace);
    }
}
