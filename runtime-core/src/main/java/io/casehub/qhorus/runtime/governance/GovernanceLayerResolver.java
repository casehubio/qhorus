package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;

import java.util.Set;

public final class GovernanceLayerResolver {

    private static final String KEY = "governance-layers";

    private GovernanceLayerResolver() {}

    public static Set<GovernanceExtractionLayer> resolve(Channel channel) {
        if (channel == null || channel.policyOverrides() == null) return Set.of();
        String csv = channel.policyOverrides().get(KEY);
        if (csv == null || csv.isBlank()) return Set.of();
        return GovernanceExtractionLayer.fromCsv(csv);
    }
}
