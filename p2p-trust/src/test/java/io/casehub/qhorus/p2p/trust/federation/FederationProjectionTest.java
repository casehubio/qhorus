package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FederationProjectionTest {

    private final Ed25519Identity identity = new Ed25519Identity();
    private final FederationProjection projection = new FederationProjection();

    @Test
    void governance_propose_federation_creates_pending_record() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer1",
                "GOVERNANCE_PROPOSE", federationProposal("mesh-beta", 0.3)));
        var record = state.federation("mesh-beta");
        assertThat(record).isNotNull();
        assertThat(record.status()).isEqualTo(FederationStatus.PENDING_OWN_VOTE);
        assertThat(record.discountFactor()).isEqualTo(0.3);
    }

    @Test
    void federation_credential_transitions_offer_sent_to_active() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer",
                "GOVERNANCE_PROPOSE", federationProposal("mesh-beta", 0.3)));
        state.federation("mesh-beta").transitionTo(FederationStatus.OFFER_SENT);

        state = projection.apply(state, makeEntry("remote-anchor",
                "FEDERATION_CREDENTIAL", "{\"meshId\":\"mesh-beta\"}"));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.ACTIVE);
    }

    @Test
    void federation_declined_transitions_offer_sent_to_declined() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer",
                "GOVERNANCE_PROPOSE", federationProposal("mesh-beta", 0.3)));
        state.federation("mesh-beta").transitionTo(FederationStatus.OFFER_SENT);

        state = projection.apply(state, makeEntry("remote-anchor",
                "FEDERATION_DECLINED", "{\"meshId\":\"mesh-beta\"}"));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.DECLINED);
    }

    @Test
    void emergency_suspend_transitions_active_to_suspended_and_zeros_discount() {
        var state = activeState("mesh-beta", 0.3);

        state = projection.apply(state, makeEntry("t4-anchor",
                "EMERGENCY_SUSPEND", "{\"federationId\":\"mesh-beta\"}"));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.EMERGENCY_SUSPENDED);
        assertThat(state.federation("mesh-beta").discountFactor()).isEqualTo(0.0);
    }

    @Test
    void suspension_lifted_transitions_suspended_to_active() {
        var state = activeState("mesh-beta", 0.3);
        state = projection.apply(state, makeEntry("t4-anchor",
                "EMERGENCY_SUSPEND", "{\"federationId\":\"mesh-beta\"}"));

        state = projection.apply(state, makeEntry("remote-anchor",
                "SUSPENSION_LIFTED", "{\"federationId\":\"mesh-beta\"}"));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.ACTIVE);
    }

    @Test
    void federation_revoked_transitions_active_to_revoking() {
        var state = activeState("mesh-beta", 0.3);

        state = projection.apply(state, makeEntry("remote-anchor",
                "FEDERATION_REVOKED", "{\"federationId\":\"mesh-beta\"}"));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.REVOKING);
        assertThat(state.federation("mesh-beta").discountFactor()).isEqualTo(0.0);
    }

    @Test
    void revoke_governance_propose_transitions_active_to_revoking() {
        var state = activeState("mesh-beta", 0.3);

        state = projection.apply(state, makeEntry("proposer",
                "GOVERNANCE_PROPOSE", revokeProposal("mesh-beta")));
        assertThat(state.federation("mesh-beta").status()).isEqualTo(FederationStatus.REVOKING);
        assertThat(state.federation("mesh-beta").discountFactor()).isEqualTo(0.0);
    }

    @Test
    void non_metadata_events_are_ignored() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did", EventDomain.COMMITMENT,
                "FULFILLED", ""));
        assertThat(state.allFederations()).isEmpty();
    }

    @Test
    void non_federation_governance_propose_is_ignored() {
        var state = projection.identity();
        String didBanProposal = "{\"proposalId\":\"p1\",\"decisionType\":\"DID_BAN\","
                + "\"action\":{\"targetDid\":\"did:key:bad\"},"
                + "\"quorumThreshold\":0.67,\"voteDurationMs\":259200000,"
                + "\"expiryTimestamp\":9999999999999,\"rationale\":\"test\"}";
        state = projection.apply(state, makeEntry("proposer",
                "GOVERNANCE_PROPOSE", didBanProposal));
        assertThat(state.allFederations()).isEmpty();
    }

    // -- helpers --

    private FederationState activeState(String meshId, double discount) {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("proposer",
                "GOVERNANCE_PROPOSE", federationProposal(meshId, discount)));
        state.federation(meshId).transitionTo(FederationStatus.OFFER_SENT);
        state.federation(meshId).transitionTo(FederationStatus.ACTIVE);
        return state;
    }

    private String federationProposal(String meshId, double discountFactor) {
        return "{\"proposalId\":\"fed-1\",\"decisionType\":\"MESH_FEDERATION\","
                + "\"action\":{\"meshId\":\"" + meshId + "\",\"discountFactor\":" + discountFactor + "},"
                + "\"quorumThreshold\":0.75,\"voteDurationMs\":604800000,"
                + "\"expiryTimestamp\":9999999999999,\"rationale\":\"test\"}";
    }

    private String revokeProposal(String federationId) {
        return "{\"proposalId\":\"rev-1\",\"decisionType\":\"MESH_FEDERATION\","
                + "\"action\":{\"action\":\"revoke\",\"federationId\":\"" + federationId + "\"},"
                + "\"quorumThreshold\":0.75,\"voteDurationMs\":604800000,"
                + "\"expiryTimestamp\":9999999999999,\"rationale\":\"revoke\"}";
    }

    private EventLogEntry makeEntry(String did, String eventType, String payload) {
        return makeEntry(did, EventDomain.METADATA, eventType, payload);
    }

    private EventLogEntry makeEntry(String did, EventDomain domain, String eventType, String payload) {
        var agent = identity.generate();
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(did, 1L)),
                did,
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                domain, eventType, payload,
                agent.keyPair().getPrivate());
    }
}
