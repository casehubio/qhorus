package io.casehub.qhorus.p2p.trust.governance;

import io.casehub.qhorus.p2p.trust.TrustTier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceProposalTest {

    @Test
    void deserializes_valid_did_ban_proposal() {
        String json = """
                {"proposalId":"p1","decisionType":"DID_BAN","action":{"targetDid":"did:key:bad"},
                 "quorumThreshold":0.67,"voteDurationMs":259200000,
                 "expiryTimestamp":9999999999999,"rationale":"equivocation"}
                """;
        var proposal = GovernanceProposal.fromJson(json);
        assertThat(proposal).isNotNull();
        assertThat(proposal.proposalId()).isEqualTo("p1");
        assertThat(proposal.decisionType()).isEqualTo(GovernanceDecisionType.DID_BAN);
        assertThat(proposal.quorumThreshold()).isEqualTo(0.67);
        assertThat(proposal.expiryTimestamp()).isEqualTo(9999999999999L);
    }

    @Test
    void returns_null_for_missing_proposal_id() {
        String json = """
                {"decisionType":"DID_BAN","action":{"targetDid":"did:key:bad"},
                 "quorumThreshold":0.67,"voteDurationMs":259200000,
                 "expiryTimestamp":9999999999999}
                """;
        assertThat(GovernanceProposal.fromJson(json)).isNull();
    }

    @Test
    void returns_null_for_invalid_decision_type() {
        String json = """
                {"proposalId":"p1","decisionType":"INVALID_TYPE","action":{},
                 "quorumThreshold":0.5}
                """;
        assertThat(GovernanceProposal.fromJson(json)).isNull();
    }

    @Test
    void returns_null_for_malformed_json() {
        assertThat(GovernanceProposal.fromJson("not-json")).isNull();
    }

    @Test
    void vote_deserializes_correctly() {
        String json = """
                {"proposalId":"p1","vote":"FOR"}
                """;
        var vote = GovernanceVote.fromJson(json);
        assertThat(vote).isNotNull();
        assertThat(vote.proposalId()).isEqualTo("p1");
        assertThat(vote.vote()).isEqualTo(GovernanceVote.VoteValue.FOR);
    }

    @Test
    void vote_returns_null_for_invalid_vote_value() {
        String json = """
                {"proposalId":"p1","vote":"MAYBE"}
                """;
        assertThat(GovernanceVote.fromJson(json)).isNull();
    }

    @Test
    void config_returns_defaults_per_decision_type() {
        var config = GovernanceConfig.defaults();

        var ban = config.configFor(GovernanceDecisionType.DID_BAN);
        assertThat(ban.quorumThreshold()).isEqualTo(0.67);
        assertThat(ban.minProposerTier()).isEqualTo(TrustTier.T3);

        var channel = config.configFor(GovernanceDecisionType.CHANNEL_POLICY);
        assertThat(channel.quorumThreshold()).isEqualTo(0.5);
        assertThat(channel.minProposerTier()).isEqualTo(TrustTier.T2);

        var federation = config.configFor(GovernanceDecisionType.MESH_FEDERATION);
        assertThat(federation.quorumThreshold()).isEqualTo(0.75);
        assertThat(federation.minProposerTier()).isEqualTo(TrustTier.T4);
    }
}
