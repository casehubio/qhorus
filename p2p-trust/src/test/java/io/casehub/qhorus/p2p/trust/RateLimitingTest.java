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

class RateLimitingTest {

    private static final long DAY_MS = 86_400_000L;
    private final SybilConfig sybilConfig = SybilConfig.defaults();
    private final TrustProjection projection = new TrustProjection(
            null, null, DecayConfig.disabled(), sybilConfig);
    private final PrivateKey signingKey =
            new Ed25519Identity().generate().keyPair().getPrivate();

    @Test
    void firstThreeEventsEarnFullTrustWeight() {
        var state = projection.identity();
        for (int i = 0; i < 3; i++) {
            state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zC" + i));
        }
        var noSybil = new TrustProjection();
        var noSybilState = noSybil.identity();
        for (int i = 0; i < 3; i++) {
            noSybilState = noSybil.apply(noSybilState, entryWithCounterparty("did:key:zAgent",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zC" + i));
        }
        assertThat(state.forDid("did:key:zAgent").trustVector().competence())
                .isEqualTo(noSybilState.forDid("did:key:zAgent").trustVector().competence());
    }

    @Test
    void fourthEventEarnsZeroTrustWeight() {
        var state = projection.identity();
        for (int i = 0; i < 3; i++) {
            state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zC" + i));
        }
        double scoreAtThree = state.forDid("did:key:zAgent").trustVector().competence();
        state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                DAY_MS + 4000, "FULFILLED", "did:key:zC3"));
        assertThat(state.forDid("did:key:zAgent").trustVector().competence())
                .isEqualTo(scoreAtThree);
    }

    @Test
    void windowResetsAfterBoundary() {
        var state = projection.identity();
        for (int i = 0; i < 3; i++) {
            state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zC" + i));
        }
        double scoreEndOfWindow1 = state.forDid("did:key:zAgent").trustVector().competence();
        state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                DAY_MS * 2 + 1000, "FULFILLED", "did:key:zC4"));
        assertThat(state.forDid("did:key:zAgent").trustVector().competence())
                .isGreaterThan(scoreEndOfWindow1);
    }

    @Test
    void eventExactlyAtWindowBoundaryTriggersReset() {
        var state = projection.identity();
        state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                DAY_MS, "FULFILLED", "did:key:zC0"));
        state = projection.apply(state, entryWithCounterparty("did:key:zAgent",
                DAY_MS * 2, "FULFILLED", "did:key:zC1"));
        assertThat(state.forDid("did:key:zAgent").eventsInWindow()).isEqualTo(1);
    }

    private EventLogEntry entryWithCounterparty(String did, long timeMs,
                                                 String eventType, String counterpartyDid) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType + "|" + counterpartyDid, signingKey);
    }
}
