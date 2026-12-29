package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MerkleTreeTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agent;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agent = identityProvider.generate();
    }

    @Test
    void tree_from_entries_produces_consistent_root() {
        var entries = List.of(
                createEntry(1L, "first"),
                createEntry(2L, "second")
        );
        var tree = MerkleTree.of(entries);
        assertNotNull(tree.root());
        assertNotEquals(MerkleHash.genesis(), tree.root());
    }

    @Test
    void identical_logs_produce_identical_roots() {
        var entries = List.of(
                createEntry(1L, "first"),
                createEntry(2L, "second")
        );
        var tree1 = MerkleTree.of(entries);
        var tree2 = MerkleTree.of(entries);
        assertEquals(tree1.root(), tree2.root());
    }

    @Test
    void divergent_logs_produce_different_roots() {
        var shared = createEntry(1L, "shared");
        var tree1 = MerkleTree.of(List.of(shared, createEntry(2L, "branch-A")));
        var tree2 = MerkleTree.of(List.of(shared, createEntry(2L, "branch-B")));
        assertNotEquals(tree1.root(), tree2.root());
    }

    @Test
    void find_divergence_returns_missing_entries() {
        var e1 = createEntry(1L, "first");
        var e2 = createEntry(2L, "second");
        var e3 = createEntry(3L, "third");
        var local = MerkleTree.of(List.of(e1, e2));
        var remote = MerkleTree.of(List.of(e1, e2, e3));
        var missing = local.findMissing(remote);
        assertEquals(1, missing.size());
        assertEquals("third", missing.get(0).payload());
    }

    @Test
    void empty_tree_has_genesis_root() {
        var tree = MerkleTree.of(List.of());
        assertEquals(MerkleHash.genesis(), tree.root());
    }

    @Test
    void single_entry_tree_root_equals_entry_hash() {
        var entry = createEntry(1L, "only");
        var tree = MerkleTree.of(List.of(entry));
        assertEquals(entry.hash(), tree.root());
    }

    private EventLogEntry createEntry(long seq, String payload) {
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload,
                agent.keyPair().getPrivate()
        );
    }
}
