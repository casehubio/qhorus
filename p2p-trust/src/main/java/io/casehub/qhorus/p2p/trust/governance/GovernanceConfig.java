package io.casehub.qhorus.p2p.trust.governance;

import io.casehub.qhorus.p2p.trust.TrustTier;

import java.util.EnumMap;
import java.util.Map;

public record GovernanceConfig(Map<GovernanceDecisionType, DecisionConfig> configs) {

    public record DecisionConfig(double quorumThreshold, long voteDurationMs, TrustTier minProposerTier) {}

    public DecisionConfig configFor(GovernanceDecisionType type) {
        return configs.getOrDefault(type, DEFAULTS.configs.get(type));
    }

    public io.casehub.qhorus.p2p.trust.federation.FederationCredentialPushConfig federationPushConfig() {
        return io.casehub.qhorus.p2p.trust.federation.FederationCredentialPushConfig.defaults();
    }


    private static final GovernanceConfig DEFAULTS = new GovernanceConfig(new EnumMap<>(Map.of(
            GovernanceDecisionType.CHANNEL_POLICY, new DecisionConfig(0.5, 86_400_000L, TrustTier.T2),
            GovernanceDecisionType.DID_BAN, new DecisionConfig(0.67, 259_200_000L, TrustTier.T3),
            GovernanceDecisionType.MESH_FEDERATION, new DecisionConfig(0.75, 604_800_000L, TrustTier.T4)
    )));

    public static GovernanceConfig defaults() {
        return DEFAULTS;
    }
}
