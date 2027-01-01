package io.casehub.qhorus.p2p.trust.governance;

import io.casehub.qhorus.p2p.trust.TrustTier;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class GovernanceState {

    private final Map<String, GovernanceProposal> proposals = new ConcurrentHashMap<>();
    private final Map<String, Map<String, GovernanceVote.VoteValue>> votes = new ConcurrentHashMap<>();

    public void addProposal(GovernanceProposal proposal) {
        proposals.putIfAbsent(proposal.proposalId(), proposal);
    }

    public void recordVote(String proposalId, String voterDid, GovernanceVote.VoteValue vote) {
        if (!proposals.containsKey(proposalId)) return;
        votes.computeIfAbsent(proposalId, k -> new ConcurrentHashMap<>())
             .put(voterDid, vote);
    }

    public GovernanceOutcome proposalStatus(String proposalId) {
        GovernanceProposal proposal = proposals.get(proposalId);
        if (proposal == null) return null;
        if (System.currentTimeMillis() > proposal.expiryTimestamp()) {
            return GovernanceOutcome.EXPIRED;
        }
        return GovernanceOutcome.ACTIVE;
    }

    public List<GovernanceProposal> activeProposals() {
        long now = System.currentTimeMillis();
        return proposals.values().stream()
                .filter(p -> now <= p.expiryTimestamp())
                .toList();
    }

    public GovernanceTally proposalResult(String proposalId,
                                          Map<String, Double> networkTrust,
                                          double totalMeshTrust,
                                          GovernanceConfig config,
                                          TrustTierConfig tierConfig) {
        GovernanceProposal proposal = proposals.get(proposalId);
        if (proposal == null) {return null;}

        double                          proposerScore = networkTrust.getOrDefault(proposal.proposerDid(), 0.0);
        TrustTier                       proposerTier  = TrustTier.fromScore(proposerScore, 1, tierConfig);
        GovernanceConfig.DecisionConfig dc            = config.configFor(proposal.decisionType());
        if (proposerTier.ordinal() < dc.minProposerTier().ordinal()) {
            return new GovernanceTally(0, 0, 0, 0, false, GovernanceOutcome.REJECTED);
        }

        Map<String, GovernanceVote.VoteValue> proposalVotes =
                votes.getOrDefault(proposalId, Map.of());

        double weightedFor = 0, weightedAgainst = 0, weightedAbstain = 0;
        for (var entry : proposalVotes.entrySet()) {
            double trust = networkTrust.getOrDefault(entry.getKey(), 0.0);
            switch (entry.getValue()) {
                case FOR -> weightedFor += trust;
                case AGAINST -> weightedAgainst += trust;
                case ABSTAIN -> weightedAbstain += trust;
            }
        }
        double participation = weightedFor + weightedAgainst + weightedAbstain;
        double participationFraction = totalMeshTrust > 0
                                       ? participation / totalMeshTrust : 0;
        boolean quorumMet = participationFraction >= proposal.quorumThreshold();

        GovernanceOutcome outcome;
        long              now = System.currentTimeMillis();
        if (now > proposal.expiryTimestamp()) {
            outcome = quorumMet
                      ? (weightedFor > weightedAgainst
                         ? GovernanceOutcome.PASSED : GovernanceOutcome.FAILED)
                      : GovernanceOutcome.EXPIRED;
        } else if (quorumMet) {
            outcome = weightedFor > weightedAgainst
                      ? GovernanceOutcome.PASSED : GovernanceOutcome.FAILED;
        } else {
            outcome = GovernanceOutcome.ACTIVE;
        }

        return new GovernanceTally(weightedFor, weightedAgainst,
                                   weightedAbstain, participationFraction, quorumMet, outcome);
    }
}
