package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import java.security.PrivateKey;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityTrackingTest {

    private final TrustProjection projection = new TrustProjection();
    private final PrivateKey signingKey =
            new Ed25519Identity().generate().keyPair().getPrivate();

    @Test
    void peerTimeoutPenalizesAvailability() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_TIMEOUT", "did:key:zTarget|general"));
        assertThat(state.forDid("did:key:zTarget").trustVector().availability())
                .isLessThan(0.5);
    }

    @Test
    void peerTimeoutDoesNotAffectOtherDimensions() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_TIMEOUT", "did:key:zTarget|general"));
        var tv = state.forDid("did:key:zTarget").trustVector();
        assertThat(tv.competence()).isEqualTo(0.5);
        assertThat(tv.reliability()).isEqualTo(0.5);
        assertThat(tv.integrity()).isEqualTo(0.5);
    }

    @Test
    void peerDeparturePenalizesAvailabilityProportionally() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_DEPARTURE", "did:key:zLeaver|3"));
        double threeCommitments = state.forDid("did:key:zLeaver").trustVector().availability();

        var state2 = projection.identity();
        state2 = projection.apply(state2, metadataEntry("did:key:zObserver",
                "PEER_DEPARTURE", "did:key:zLeaver2|1"));
        double oneCommitment = state2.forDid("did:key:zLeaver2").trustVector().availability();

        assertThat(threeCommitments).isLessThan(oneCommitment);
    }

    @Test
    void peerDepartureWithZeroCommitmentsAppliesBasePenalty() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_DEPARTURE", "did:key:zLeaver|0"));
        assertThat(state.forDid("did:key:zLeaver").trustVector().availability())
                .isLessThan(0.5);
    }

    @Test
    void multiplePeerTimeoutsAccumulate() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObs1",
                "PEER_TIMEOUT", "did:key:zTarget|ch1"));
        double afterOne = state.forDid("did:key:zTarget").trustVector().availability();

        state = projection.apply(state, metadataEntry("did:key:zObs2",
                "PEER_TIMEOUT", "did:key:zTarget|ch2"));
        double afterTwo = state.forDid("did:key:zTarget").trustVector().availability();

        assertThat(afterTwo).isLessThan(afterOne);
    }

    @Test
    void malformedPeerTimeoutPayloadIgnored() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_TIMEOUT", ""));
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_TIMEOUT", "onlyOnePart"));
        assertThat(state.forDid("did:key:zObserver").trustVector().availability())
                .isEqualTo(0.5);
    }

    @Test
    void malformedPeerDeparturePayloadIgnored() {
        var state = projection.identity();
        state = projection.apply(state, metadataEntry("did:key:zObserver",
                "PEER_DEPARTURE", "did:key:zLeaver|notANumber"));
        assertThat(state.forDid("did:key:zLeaver").trustVector().availability())
                .isEqualTo(0.5);
    }

    @Test
    void availabilityAffectsTierComputation() {
        var state = projection.identity();
        var config = TrustTierConfig.defaults();

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentEntry("did:key:zAgent", "FULFILLED"));
        }
        assertThat(state.forDid("did:key:zAgent").tier(config)).isNotEqualTo(TrustTier.T0);

        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, metadataEntry("did:key:zObs",
                    "PEER_TIMEOUT", "did:key:zAgent|ch" + i));
        }
        assertThat(state.forDid("did:key:zAgent").trustVector().availability())
                .isLessThan(0.2);
    }

    private EventLogEntry metadataEntry(String emitterDid, String eventType, String payload) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(emitterDid, 1L)),
                emitterDid, HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.METADATA, eventType, payload, signingKey);
    }

    private EventLogEntry commitmentEntry(String did, String eventType) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(did, 1L)),
                did, HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.COMMITMENT, eventType, "c|" + eventType, signingKey);
    }
}
