package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.AppendResult;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.trust.governance.GovernanceConfig;
import io.casehub.qhorus.p2p.trust.governance.GovernanceOutcome;
import io.casehub.qhorus.p2p.trust.governance.GovernanceProjection;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EquivocationGovernanceIntegrationTest {

    private final Ed25519Identity identity = new Ed25519Identity();

    @Test
    void equivocation_detection_through_governance_ban() {
        var badActor = identity.generate();
        var detector = identity.generate();
        var voter1 = identity.generate();
        var voter2 = identity.generate();

        // 1. EventLog detects equivocation
        var log = new EventLog(identity, detector.did());
        var entry1 = createEntry(badActor, MerkleHash.genesis(), 1L, "original");
        log.append(entry1);
        var forked = createEntry(badActor, MerkleHash.genesis(), 1L, "forked");
        AppendResult result = log.append(forked);
        assertThat(result.status()).isEqualTo(AppendResult.Status.EQUIVOCATION_DETECTED);
        assertThat(result.equivocationProof().detectorDid()).isEqualTo(detector.did());

        // 2. TrustProjection zeroes integrity via EQUIVOCATION_PROOF event
        var trustProjection = new TrustProjection();
        var trustState = trustProjection.identity();
        trustState = trustProjection.apply(trustState,
                makeEntry(badActor, EventDomain.COMMITMENT, "FULFILLED", ""));
        assertThat(trustState.forDid(badActor.did()).trustVector().integrity())
                .isGreaterThan(0.4);

        String proofPayload = "{\"equivocatingDid\":\"" + badActor.did() + "\"}";
        trustState = trustProjection.apply(trustState,
                makeEntry(detector, EventDomain.METADATA, "EQUIVOCATION_PROOF", proofPayload));
        assertThat(trustState.forDid(badActor.did()).trustVector().integrity())
                .isLessThan(0.001);

        // 3. Governance ban proposal and vote
        var govProjection = new GovernanceProjection(GovernanceConfig.defaults());
        var govState = govProjection.identity();

        String banProposal = "{\"proposalId\":\"ban-1\",\"decisionType\":\"DID_BAN\","
                + "\"action\":{\"targetDid\":\"" + badActor.did() + "\"},"
                + "\"quorumThreshold\":0.67,\"voteDurationMs\":259200000,"
                + "\"expiryTimestamp\":9999999999999,\"rationale\":\"equivocation detected\"}";

        govState = govProjection.apply(govState,
                makeEntry(detector, EventDomain.METADATA, "GOVERNANCE_PROPOSE", banProposal));
        govState = govProjection.apply(govState,
                makeEntry(voter1, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"ban-1\",\"vote\":\"FOR\"}"));
        govState = govProjection.apply(govState,
                makeEntry(voter2, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"ban-1\",\"vote\":\"FOR\"}"));

        Map<String, Double> trust = Map.of(
                detector.did(), 0.9, voter1.did(), 0.5, voter2.did(), 0.5);
        var config = GovernanceConfig.defaults();
        var tierConfig = TrustTierConfig.defaults();
        var tally = govState.proposalResult("ban-1", trust, 1.0, config, tierConfig);
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.PASSED);
        assertThat(tally.quorumMet()).isTrue();
    }

    @Test
    void sybil_cluster_votes_carry_no_weight() {
        var proposer = identity.generate();
        var honest = identity.generate();
        var sybil1 = identity.generate();
        var sybil2 = identity.generate();
        var sybil3 = identity.generate();

        var govProjection = new GovernanceProjection(GovernanceConfig.defaults());
        var state = govProjection.identity();

        String proposal = "{\"proposalId\":\"p1\",\"decisionType\":\"DID_BAN\","
                + "\"action\":{\"targetDid\":\"did:key:target\"},"
                + "\"quorumThreshold\":0.5,\"voteDurationMs\":259200000,"
                + "\"expiryTimestamp\":9999999999999,\"rationale\":\"test\"}";

        state = govProjection.apply(state,
                makeEntry(proposer, EventDomain.METADATA, "GOVERNANCE_PROPOSE", proposal));

        // Sybils vote FOR
        state = govProjection.apply(state,
                makeEntry(sybil1, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));
        state = govProjection.apply(state,
                makeEntry(sybil2, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));
        state = govProjection.apply(state,
                makeEntry(sybil3, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"p1\",\"vote\":\"FOR\"}"));

        // Honest voter votes AGAINST
        state = govProjection.apply(state,
                makeEntry(honest, EventDomain.METADATA, "GOVERNANCE_VOTE",
                        "{\"proposalId\":\"p1\",\"vote\":\"AGAINST\"}"));

        // Sybils have near-zero network trust; honest has high trust
        Map<String, Double> trust = Map.of(
                proposer.did(), 0.9,
                sybil1.did(), 0.001,
                sybil2.did(), 0.001,
                sybil3.did(), 0.001,
                honest.did(), 0.9);
        var config = GovernanceConfig.defaults();
        var tierConfig = TrustTierConfig.defaults();
        var tally = state.proposalResult("p1", trust, 1.0, config, tierConfig);

        // Despite 3-to-1 vote count, trust-weighted outcome is FAILED
        assertThat(tally.weightedAgainst()).isGreaterThan(tally.weightedFor());
        assertThat(tally.outcome()).isEqualTo(GovernanceOutcome.FAILED);
    }

    private EventLogEntry createEntry(PeerIdentity agent, MerkleHash prevHash,
                                       long seq, String payload) {
        return EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE, "COMMAND", payload,
                agent.keyPair().getPrivate());
    }

    private EventLogEntry makeEntry(PeerIdentity agent, EventDomain domain,
                                     String eventType, String payload) {
        return EventLogEntry.create(MerkleHash.genesis(),
                VectorClock.of(Map.of(agent.did(), 1L)),
                agent.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                domain, eventType, payload,
                agent.keyPair().getPrivate());
    }
}
