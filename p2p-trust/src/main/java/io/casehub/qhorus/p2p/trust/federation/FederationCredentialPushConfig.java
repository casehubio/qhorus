package io.casehub.qhorus.p2p.trust.federation;

public record FederationCredentialPushConfig(
        double massChangeFraction,
        int topRankThreshold,
        long minPushIntervalMs,
        int maxForeignDids,
        int minAnchorWeightCount
) {
    public static FederationCredentialPushConfig defaults() {
        return new FederationCredentialPushConfig(0.05, 50, 86_400_000L, 500, 1);
    }
}
