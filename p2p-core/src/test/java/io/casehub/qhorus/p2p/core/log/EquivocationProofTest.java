package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EquivocationProofTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agent;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agent = identityProvider.generate();
    }

    @Test
    void verification_succeeds_for_valid_fork_proof() {
        MerkleHash prevHash = MerkleHash.genesis();
        var entry1 = createEntry(agent, prevHash, 1L, "payload-A");
        var entry2 = createEntry(agent, prevHash, 1L, "payload-B");

        var proof = new EquivocationProof(
                agent.did(), prevHash, entry1, entry2, "detector-did");

        assertThat(proof.verify(identityProvider)).isTrue();
    }

    @Test
    void verification_fails_when_previous_hashes_differ() {
        var entry1 = createEntry(agent, MerkleHash.genesis(), 1L, "payload-A");
        var entry2 = createEntry(agent, entry1.hash(), 2L, "payload-B");

        var proof = new EquivocationProof(
                agent.did(), MerkleHash.genesis(), entry1, entry2, "detector-did");

        assertThat(proof.verify(identityProvider)).isFalse();
    }

    @Test
    void verification_fails_when_hashes_are_equal() {
        var entry = createEntry(agent, MerkleHash.genesis(), 1L, "payload-A");

        var proof = new EquivocationProof(
                agent.did(), MerkleHash.genesis(), entry, entry, "detector-did");

        assertThat(proof.verify(identityProvider)).isFalse();
    }

    @Test
    void verification_fails_when_entries_from_different_dids() {
        var otherAgent = identityProvider.generate();
        var entry1 = createEntry(agent, MerkleHash.genesis(), 1L, "payload-A");
        var entry2 = createEntry(otherAgent, MerkleHash.genesis(), 1L, "payload-B");

        var proof = new EquivocationProof(
                agent.did(), MerkleHash.genesis(), entry1, entry2, "detector-did");

        assertThat(proof.verify(identityProvider)).isFalse();
    }

    @Test
    void verification_fails_when_equivocating_did_does_not_match_entries() {
        var entry1 = createEntry(agent, MerkleHash.genesis(), 1L, "payload-A");
        var entry2 = createEntry(agent, MerkleHash.genesis(), 1L, "payload-B");

        var proof = new EquivocationProof(
                "did:key:someone-else", MerkleHash.genesis(), entry1, entry2, "detector-did");

        assertThat(proof.verify(identityProvider)).isFalse();
    }

    @Test
    void append_result_factory_methods_produce_correct_status() {
        var entry = createEntry(agent, MerkleHash.genesis(), 1L, "test");

        assertThat(AppendResult.accepted(entry).status())
                .isEqualTo(AppendResult.Status.ACCEPTED);
        assertThat(AppendResult.rejected(entry).status())
                .isEqualTo(AppendResult.Status.REJECTED);

        var proof = new EquivocationProof(
                agent.did(), MerkleHash.genesis(), entry, entry, "detector");
        assertThat(AppendResult.equivocation(entry, proof).status())
                .isEqualTo(AppendResult.Status.EQUIVOCATION_DETECTED);
        assertThat(AppendResult.equivocation(entry, proof).equivocationProof())
                .isSameAs(proof);
    }

    private EventLogEntry createEntry(PeerIdentity agent,
                                       MerkleHash prevHash, long seq, String payload) {
        return EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE, "COMMAND", payload,
                agent.keyPair().getPrivate());
    }
}
