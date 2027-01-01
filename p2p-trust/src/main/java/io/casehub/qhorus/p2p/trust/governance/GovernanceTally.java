package io.casehub.qhorus.p2p.trust.governance;

public record GovernanceTally(
        double weightedFor,
        double weightedAgainst,
        double weightedAbstain,
        double participationFraction,
        boolean quorumMet,
        GovernanceOutcome outcome
) {
}
