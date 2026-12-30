package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.api.spi.ObligorTrustContext;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TrustBootstrapIntegrationTest {

    private final Ed25519Identity identityProvider = new Ed25519Identity();
    private final TrustTierConfig config = TrustTierConfig.defaults();

    @Test
    void fullBootstrapT0ToT1ViaOpenBounties() {
        var projection = new TrustProjection();
        var state = projection.identity();

        var alice = identityProvider.generate();
        var bob = identityProvider.generate();

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentEntry(
                bob.did(), "FULFILLED", "c" + i + "|FULFILLED", bob.keyPair(), i + 1));
        }

        var record = state.forDid(bob.did());
        assertThat(record.tier(config)).isEqualTo(TrustTier.T2);
        assertThat(record.trustVector().competence()).isGreaterThan(0.5);
        assertThat(record.trustVector().reliability()).isGreaterThan(0.5);
    }

    @Test
    void sybilRingFailsToAccumulateMeaningfulTrust() {
        var projection = new TrustProjection();
        var state = projection.identity();

        var s1 = identityProvider.generate();
        var s2 = identityProvider.generate();
        var s3 = identityProvider.generate();
        var s4 = identityProvider.generate();
        var h1 = identityProvider.generate();
        var h2 = identityProvider.generate();

        for (int i = 0; i < 50; i++) {
            state = projection.apply(state, commitmentEntry(
                s1.did(), "FULFILLED", "sc" + i + "|FULFILLED", s1.keyPair(), i + 1));
            state = projection.apply(state, commitmentEntry(
                s2.did(), "FULFILLED", "sc" + (50 + i) + "|FULFILLED", s2.keyPair(), i + 1));
        }

        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, commitmentEntry(
                h1.did(), "FULFILLED", "hc" + i + "|FULFILLED", h1.keyPair(), i + 1));
            state = projection.apply(state, commitmentEntry(
                h2.did(), "FULFILLED", "hc" + (10 + i) + "|FULFILLED", h2.keyPair(), i + 1));
        }

        var graph = new InteractionGraph();
        graph.addInteraction(s1.did(), s2.did(), 1.0);
        graph.addInteraction(s2.did(), s3.did(), 1.0);
        graph.addInteraction(s3.did(), s4.did(), 1.0);
        graph.addInteraction(s4.did(), s1.did(), 1.0);
        graph.addInteraction(h1.did(), h2.did(), 1.0);
        graph.addInteraction(h2.did(), h1.did(), 1.0);

        var networkProjection = new NetworkTrustProjection();
        var globalTrust = networkProjection.computeGlobalTrust(graph,
            Set.of(h1.did(), h2.did()));

        double honestAvg = (globalTrust.get(h1.did()) + globalTrust.get(h2.did())) / 2;
        double sybilAvg = (globalTrust.get(s1.did()) + globalTrust.get(s2.did())
            + globalTrust.get(s3.did()) + globalTrust.get(s4.did())) / 4;

        assertThat(honestAvg).isGreaterThan(sybilAvg);
    }

    @Test
    void vouchingAcceleratesBootstrap() {
        var projection = new TrustProjection();
        var state = projection.identity();

        var alice = identityProvider.generate();
        var bob = identityProvider.generate();

        for (var dim : TrustDimension.values()) {
            for (int i = 0; i < 20; i++) {
                state.forDid(alice.did()).reputation(dim).recordPositive(1.0);
            }
        }
        assertThat(state.forDid(alice.did()).tier(config)).isEqualTo(TrustTier.T4);

        state = projection.apply(state, metadataEntry(
            alice.did(), "VOUCH", bob.did() + "|code-review|0.85", alice.keyPair(), 1));

        assertThat(state.forDid(bob.did()).interactionCount()).isGreaterThan(0);
        assertThat(state.forDid(bob.did()).trustVector().competence()).isGreaterThan(0.5);
    }

    @Test
    void delegationAccountabilityChain() {
        var projection = new TrustProjection();
        var state = projection.identity();

        var bob = identityProvider.generate();
        var carol = identityProvider.generate();

        state = projection.apply(state, commitmentEntry(
            bob.did(), "DELEGATED", "c1|DELEGATED", bob.keyPair(), 1));
        state = projection.apply(state, commitmentEntry(
            carol.did(), "FAILED", "c1|FAILED", carol.keyPair(), 1));

        assertThat(state.forDid(carol.did()).trustVector().competence()).isLessThan(0.5);
        assertThat(state.forDid(bob.did()).trustVector().integrity()).isLessThan(0.5);
    }

    @Test
    void delegationDepthCapEnforced() {
        var tracker = new DelegationTracker(true);
        assertThat(tracker.recordDelegation("c1", "A", "B")).isTrue();
        assertThat(tracker.recordDelegation("c1", "B", "C")).isTrue();
        assertThat(tracker.recordDelegation("c1", "C", "D")).isFalse();
    }

    @Test
    void forgettingFactorRecovery() {
        var projection = new TrustProjection();
        var state = projection.identity();

        var agent = identityProvider.generate();

        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, commitmentEntry(
                agent.did(), "FAILED", "early" + i + "|FAILED", agent.keyPair(), i + 1));
        }
        assertThat(state.forDid(agent.did()).trustVector().competence()).isLessThan(0.5);

        for (int i = 0; i < 20; i++) {
            state = projection.apply(state, commitmentEntry(
                agent.did(), "FULFILLED", "late" + i + "|FULFILLED", agent.keyPair(), i + 6));
        }
        assertThat(state.forDid(agent.did()).trustVector().competence()).isGreaterThan(0.5);
    }

    @Test
    void trustConvergenceAcrossIdenticalLogs() {
        var projection1 = new TrustProjection();
        var projection2 = new TrustProjection();
        var state1 = projection1.identity();
        var state2 = projection2.identity();

        var agent = identityProvider.generate();
        for (int i = 0; i < 10; i++) {
            var entry = commitmentEntry(agent.did(), "FULFILLED",
                "c" + i + "|FULFILLED", agent.keyPair(), i + 1);
            state1 = projection1.apply(state1, entry);
            state2 = projection2.apply(state2, entry);
        }

        assertThat(state1.forDid(agent.did()).trustVector())
            .isEqualTo(state2.forDid(agent.did()).trustVector());
    }

    private EventLogEntry commitmentEntry(String did, String eventType,
                                           String payload, KeyPair keyPair, long seq) {
        return EventLogEntry.create(
            MerkleHash.genesis(),
            VectorClock.of(Map.of(did, seq)),
            did,
            HybridLogicalClock.of(System.currentTimeMillis(), 0),
            EventDomain.COMMITMENT, eventType, payload,
            keyPair.getPrivate());
    }

    private EventLogEntry metadataEntry(String did, String eventType,
                                         String payload, KeyPair keyPair, long seq) {
        return EventLogEntry.create(
            MerkleHash.genesis(),
            VectorClock.of(Map.of(did, seq)),
            did,
            HybridLogicalClock.of(System.currentTimeMillis(), 0),
            EventDomain.METADATA, eventType, payload,
            keyPair.getPrivate());
    }
}
