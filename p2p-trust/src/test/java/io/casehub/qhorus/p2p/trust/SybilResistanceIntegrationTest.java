package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SybilResistanceIntegrationTest {

    private static final long DAY_MS = 86_400_000L;
    private final Ed25519Identity identityProvider = new Ed25519Identity();

    @Test
    void honestAgentEarnsMoreTrustThanSybilFarmer() {
        var projection = new TrustProjection(null, null,
                DecayConfig.disabled(), SybilConfig.defaults());
        var state = projection.identity();

        var honest = identityProvider.generate();
        var sybil = identityProvider.generate();

        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    honest.did(), DAY_MS * (i + 1), "FULFILLED",
                    "did:key:zCounterparty" + i, honest.keyPair()));
        }

        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    sybil.did(), DAY_MS * (i + 1), "FULFILLED",
                    "did:key:zSameCounterparty", sybil.keyPair()));
        }

        assertThat(state.forDid(honest.did()).trustVector().competence())
                .isGreaterThan(state.forDid(sybil.did()).trustVector().competence());
    }

    @Test
    void sybilRingWithDiversityAndEigenTrustIsIsolated() {
        var projection = new TrustProjection(null, null,
                DecayConfig.disabled(), SybilConfig.defaults());
        var state = projection.identity();

        var s1 = identityProvider.generate();
        var s2 = identityProvider.generate();
        var h1 = identityProvider.generate();
        var h2 = identityProvider.generate();

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    s1.did(), DAY_MS * (i + 1), "FULFILLED", s2.did(), s1.keyPair()));
            state = projection.apply(state, commitmentWithCounterparty(
                    s2.did(), DAY_MS * (i + 1) + 1000, "FULFILLED", s1.did(), s2.keyPair()));
        }

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    h1.did(), DAY_MS * (i + 1), "FULFILLED", h2.did(), h1.keyPair()));
            state = projection.apply(state, commitmentWithCounterparty(
                    h2.did(), DAY_MS * (i + 1) + 1000, "FULFILLED", h1.did(), h2.keyPair()));
        }

        var graph = new InteractionGraph();
        graph.addInteraction(s1.did(), s2.did(), 1.0);
        graph.addInteraction(s2.did(), s1.did(), 1.0);
        graph.addInteraction(h1.did(), h2.did(), 1.0);
        graph.addInteraction(h2.did(), h1.did(), 1.0);

        var globalTrust = new NetworkTrustProjection().computeGlobalTrust(
                graph, Set.of(h1.did(), h2.did()));

        double honestAvg = (globalTrust.get(h1.did()) + globalTrust.get(h2.did())) / 2;
        double sybilAvg = (globalTrust.get(s1.did()) + globalTrust.get(s2.did())) / 2;
        assertThat(honestAvg).isGreaterThan(sybilAvg);
    }

    @Test
    void backwardCompatibleReplayOfTwoFieldEvents() {
        var projection = new TrustProjection(null, null,
                DecayConfig.disabled(), SybilConfig.defaults());
        var noSybil = new TrustProjection();

        var state = projection.identity();
        var noSybilState = noSybil.identity();

        var agent = identityProvider.generate();
        for (int i = 0; i < 3; i++) {
            var entry = commitment(agent.did(), DAY_MS * (i + 1),
                    "FULFILLED", agent.keyPair());
            state = projection.apply(state, entry);
            noSybilState = noSybil.apply(noSybilState, entry);
        }

        assertThat(state.forDid(agent.did()).trustVector().competence())
                .isEqualTo(noSybilState.forDid(agent.did()).trustVector().competence());
    }

    @Test
    void negativeEventsNotRateLimited() {
        var config = new SybilConfig(0.0, 3, DAY_MS);
        var projection = new TrustProjection(null, null,
                                             DecayConfig.disabled(), config);
        var state = projection.identity();

        var agent = identityProvider.generate();

        for (int i = 0; i < 3; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    agent.did(), 1000L + i, "FULFILLED",
                    "did:key:zCounterparty" + i, agent.keyPair()));
        }

        double competenceBefore = state.forDid(agent.did()).trustVector().competence();

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentWithCounterparty(
                    agent.did(), 1000L + 3 + i, "FAILED",
                    "did:key:zCounterparty" + (3 + i), agent.keyPair()));
        }

        double competenceAfter = state.forDid(agent.did()).trustVector().competence();
        assertThat(competenceAfter).isLessThan(competenceBefore);
        assertThat(competenceAfter).isLessThan(0.5);
    }


    private EventLogEntry commitmentWithCounterparty(String did, long timeMs,
            String eventType, String counterpartyDid, KeyPair keyPair) {
        return EventLogEntry.create(MerkleHash.genesis(),
                VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType + "|" + counterpartyDid,
                keyPair.getPrivate());
    }

    private EventLogEntry commitment(String did, long timeMs,
            String eventType, KeyPair keyPair) {
        return EventLogEntry.create(MerkleHash.genesis(),
                VectorClock.of(Map.of(did, 1L)), did,
                HybridLogicalClock.of(timeMs, 0), EventDomain.COMMITMENT,
                eventType, "c|" + eventType, keyPair.getPrivate());
    }
}
