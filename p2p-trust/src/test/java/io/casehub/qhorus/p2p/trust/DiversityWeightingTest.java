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

class DiversityWeightingTest {

    private static final long DAY_MS = 86_400_000L;
    private final SybilConfig sybilConfig = SybilConfig.defaults();
    private final TrustProjection projection = new TrustProjection(
            null, null, DecayConfig.disabled(), sybilConfig);
    private final PrivateKey signingKey =
            new Ed25519Identity().generate().keyPair().getPrivate();

    @Test
    void singleCounterpartyAcrossManyEventsReducesTrust() {
        var noSybil = new TrustProjection();
        var sybilState = projection.identity();
        var noSybilState = noSybil.identity();

        for (int i = 0; i < 10; i++) {
            var entry = entryWithCounterparty("did:key:zAgent",
                    DAY_MS * (i + 1), "FULFILLED", "did:key:zSameCounterparty");
            sybilState = projection.apply(sybilState, entry);
            noSybilState = noSybil.apply(noSybilState, entry);
        }
        assertThat(sybilState.forDid("did:key:zAgent").trustVector().competence())
                .isLessThan(noSybilState.forDid("did:key:zAgent").trustVector().competence());
    }

    @Test
    void diverseCounterpartiesMaintainFullTrustWeight() {
        var noSybil = new TrustProjection();
        var sybilState = projection.identity();
        var noSybilState = noSybil.identity();

        for (int i = 0; i < 3; i++) {
            var entry = entryWithCounterparty("did:key:zAgent",
                    DAY_MS * (i + 1), "FULFILLED", "did:key:zCounterparty" + i);
            sybilState = projection.apply(sybilState, entry);
            noSybilState = noSybil.apply(noSybilState, entry);
        }
        assertThat(sybilState.forDid("did:key:zAgent").trustVector().competence())
                .isEqualTo(noSybilState.forDid("did:key:zAgent").trustVector().competence());
    }

    @Test
    void twoFieldPayloadAppliesNoDiversityDiscount() {
        var sybilState = projection.identity();
        var entry = entryAt("did:key:zAgent", DAY_MS, "FULFILLED");
        sybilState = projection.apply(sybilState, entry);
        assertThat(sybilState.forDid("did:key:zAgent").trustVector().competence())
                .isGreaterThan(0.5);
    }

    @Test
    void multipleDIDsHaveIndependentDiversityTracking() {
        var state = projection.identity();
        state = projection.apply(state, entryWithCounterparty("did:key:zA",
                DAY_MS, "FULFILLED", "did:key:zC1"));
        state = projection.apply(state, entryWithCounterparty("did:key:zB",
                DAY_MS, "FULFILLED", "did:key:zC2"));
        assertThat(state.forDid("did:key:zA").uniqueCounterpartyCount()).isEqualTo(1);
        assertThat(state.forDid("did:key:zB").uniqueCounterpartyCount()).isEqualTo(1);
    }

    private EventLogEntry entryWithCounterparty(String did, long timeMs,
                                                 String eventType, String counterpartyDid) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType + "|" + counterpartyDid, signingKey);
    }

    private EventLogEntry entryAt(String did, long timeMs, String eventType) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType, signingKey);
    }
}
