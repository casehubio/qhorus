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

class SybilCompositionTest {

    private static final long DAY_MS = 86_400_000L;
    private final PrivateKey signingKey =
            new Ed25519Identity().generate().keyPair().getPrivate();

    @Test
    void disabledSybilConfigMatchesNoSybilProjection() {
        var sybilProjection = new TrustProjection(null, null,
                DecayConfig.disabled(), SybilConfig.disabled());
        var noSybilProjection = new TrustProjection();

        var sybilState = sybilProjection.identity();
        var noSybilState = noSybilProjection.identity();

        for (int i = 0; i < 5; i++) {
            var entry = entryWithCounterparty("did:key:zA", DAY_MS * (i + 1),
                    "FULFILLED", "did:key:zC" + i);
            sybilState = sybilProjection.apply(sybilState, entry);
            noSybilState = noSybilProjection.apply(noSybilState, entry);
        }
        assertThat(sybilState.forDid("did:key:zA").trustVector())
                .isEqualTo(noSybilState.forDid("did:key:zA").trustVector());
    }

    @Test
    void noArgConstructorDefaultsToSybilDisabled() {
        var projection = new TrustProjection();
        var state = projection.identity();
        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, entryWithCounterparty("did:key:zA",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zSame"));
        }
        assertThat(state.forDid("did:key:zA").trustVector().competence())
                .isGreaterThan(0.8);
    }

    @Test
    void lowDiversityAndOverRateCapGetsNearZeroWeight() {
        var projection = new TrustProjection(null, null,
                DecayConfig.disabled(), SybilConfig.defaults());
        var state = projection.identity();
        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, entryWithCounterparty("did:key:zA",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zSame"));
        }
        var noSybil = new TrustProjection();
        var noSybilState = noSybil.identity();
        for (int i = 0; i < 10; i++) {
            noSybilState = noSybil.apply(noSybilState, entryWithCounterparty("did:key:zA",
                    DAY_MS + i * 1000, "FULFILLED", "did:key:zSame"));
        }
        assertThat(state.forDid("did:key:zA").trustVector().competence())
                .isLessThan(noSybilState.forDid("did:key:zA").trustVector().competence());
    }

    private EventLogEntry entryWithCounterparty(String did, long timeMs,
                                                 String eventType, String counterpartyDid) {
        return EventLogEntry.create(
                MerkleHash.genesis(), VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType + "|" + counterpartyDid, signingKey);
    }
}
