package io.casehub.qhorus.p2p.trust.governance;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import io.casehub.qhorus.p2p.trust.TrustTierConfig;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceProjectionTest {

    private final Ed25519Identity identity = new Ed25519Identity();
    private final GovernanceConfig config = GovernanceConfig.defaults();
    private final TrustTierConfig tierConfig = TrustTierConfig.defaults();
    private final GovernanceProjection projection = new GovernanceProjection(config);

    @Test
    void proposal_event_creates_active_proposal() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer1",
                "GOVERNANCE_PROPOSE", validProposal("p1")));

        assertThat(state.proposalStatus("p1")).isEqualTo(GovernanceOutcome.ACTIVE);
        assertThat(state.activeProposals()).hasSize(1);
    }

    @Test
    void vote_recorded_against_proposal() {
        var state = applyProposalAndVote("p1", "voter1", "FOR");

        Map<String, Double> trust = Map.of("proposer", 0.9, "voter1", 0.8);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.weightedFor()).isEqualTo(0.8);
    }

    @Test
    void last_vote_from_did_wins() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"AGAINST\"}"));

        var tally = state.proposalResult("p1", Map.of("proposer", 0.9, "voter1", 1.0), 1.0, config, tierConfig);
        assertThat(tally.weightedFor()).isEqualTo(0.0);
        assertThat(tally.weightedAgainst()).isEqualTo(1.0);
    }

    @Test
    void tally_weights_votes_by_network_trust() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("high-trust", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));
        state = projection.apply(state, makeEntry("low-trust", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"AGAINST\"}"));

        Map<String, Double> trust = Map.of("proposer", 0.9, "high-trust", 0.9, "low-trust", 0.1);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.weightedFor()).isEqualTo(0.9);
        assertThat(tally.weightedAgainst()).isEqualTo(0.1);
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.PASSED);
    }

    @Test
    void quorum_not_met_when_participation_insufficient() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));

        Map<String, Double> trust = Map.of("proposer", 0.9, "voter1", 0.1);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.quorumMet()).isFalse();
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.ACTIVE);
    }

    @Test
    void expired_proposal_resolves_as_expired() {
        var state = projection.identity();
        String expiredProposal = """
                {"proposalId":"p1","decisionType":"DID_BAN",
                 "action":{"targetDid":"did:key:bad"},
                 "quorumThreshold":0.67,"voteDurationMs":1000,
                 "expiryTimestamp":1,"rationale":"test"}
                """;
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", expiredProposal));

        assertThat(state.proposalStatus("p1")).isEqualTo(GovernanceOutcome.EXPIRED);
    }

    @Test
    void zero_trust_did_vote_contributes_nothing() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("sybil", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));

        Map<String, Double> trust = Map.of("proposer", 0.9, "sybil", 0.0);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.weightedFor()).isEqualTo(0.0);
    }

    @Test
    void vote_for_nonexistent_proposal_is_ignored() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"nonexistent\",\"vote\":\"FOR\"}"));

        assertThat(state.proposalResult("nonexistent", Map.of(), 1.0, config, tierConfig)).isNull();
    }

    @Test
    void invalid_proposal_is_ignored() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", "not-json"));

        assertThat(state.activeProposals()).isEmpty();
    }

    @Test
    void abstain_counts_toward_quorum_but_not_outcome() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("v1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));
        state = projection.apply(state, makeEntry("v2", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"ABSTAIN\"}"));

        Map<String, Double> trust = Map.of("proposer", 0.9, "v1", 0.4, "v2", 0.4);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.participationFraction()).isEqualTo(0.8);
        assertThat(tally.quorumMet()).isTrue();
        assertThat(tally.weightedFor()).isEqualTo(0.4);
        assertThat(tally.weightedAbstain()).isEqualTo(0.4);
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.PASSED);
    }

    @Test
    void non_metadata_events_are_ignored() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did", "FULFILLED", ""));
        assertThat(state.activeProposals()).isEmpty();
    }

    @Test
    void proposer_below_minimum_tier_is_rejected() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("low-trust-proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));

        Map<String, Double> trust = Map.of("low-trust-proposer", 0.3, "voter1", 0.9);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.REJECTED);
        assertThat(tally.weightedFor()).isEqualTo(0);
    }

    @Test
    void proposer_at_minimum_tier_is_accepted() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("t3-proposer", "GOVERNANCE_PROPOSE", validProposal("p1")));
        state = projection.apply(state, makeEntry("voter1", "GOVERNANCE_VOTE",
                "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));

        Map<String, Double> trust = Map.of("t3-proposer", 0.8, "voter1", 0.9);
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);
        assertThat(tally.outcome()).isNotEqualTo(GovernanceOutcome.REJECTED);
    }

    // -- helpers --

    private String validProposal(String id) {
        return """
                {"proposalId":"%s","decisionType":"DID_BAN",
                 "action":{"targetDid":"did:key:bad"},
                 "quorumThreshold":0.67,"voteDurationMs":259200000,
                 "expiryTimestamp":9999999999999,"rationale":"test"}
                """.formatted(id);
    }

    private GovernanceState applyProposalAndVote(String proposalId,
                                                  String voterId, String vote) {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer", "GOVERNANCE_PROPOSE", validProposal(proposalId)));
        state = projection.apply(state, makeEntry(voterId, "GOVERNANCE_VOTE",
                "{\"proposalId\":\"%s\",\"vote\":\"%s\"}".formatted(proposalId, vote)));
        return state;
    }

    private EventLogEntry makeEntry(String did, String eventType, String payload) {
        var agent = identity.generate();
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(did, 1L)),
                did,
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.METADATA, eventType, payload,
                agent.keyPair().getPrivate());
    }
}
