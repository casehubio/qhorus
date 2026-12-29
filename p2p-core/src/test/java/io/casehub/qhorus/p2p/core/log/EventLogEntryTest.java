package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EventLogEntryTest {

    @Test
    void entry_hash_includes_all_integrity_fields() throws Exception {
        var keyPair = ed25519KeyPair();
        var entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of("agent-1", 1L)),
                "did:key:agent-1",
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "payload-data",
                keyPair.getPrivate()
        );

        assertNotNull(entry.hash());
        assertNotEquals(MerkleHash.genesis(), entry.hash());
    }

    @Test
    void signature_verifies_with_correct_key() throws Exception {
        var keyPair = ed25519KeyPair();
        var entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of("agent-1", 1L)),
                "did:key:agent-1",
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "test-payload",
                keyPair.getPrivate()
        );

        assertTrue(entry.verify(keyPair.getPublic()));
    }

    @Test
    void signature_rejects_wrong_key() throws Exception {
        var keyPair1 = ed25519KeyPair();
        var keyPair2 = ed25519KeyPair();
        var entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of("agent-1", 1L)),
                "did:key:agent-1",
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "test-payload",
                keyPair1.getPrivate()
        );

        assertFalse(entry.verify(keyPair2.getPublic()));
    }

    @Test
    void entry_hash_changes_when_payload_differs() throws Exception {
        var keyPair = ed25519KeyPair();
        var clock = VectorClock.of(Map.of("agent-1", 1L));
        var hlc = HybridLogicalClock.of(1000L, 0);
        var prev = MerkleHash.genesis();

        var entry1 = EventLogEntry.create(prev, clock, "did:key:agent-1", hlc, EventDomain.MESSAGE, "COMMAND", "payload-A", keyPair.getPrivate());
        var entry2 = EventLogEntry.create(prev, clock, "did:key:agent-1", hlc, EventDomain.MESSAGE, "COMMAND", "payload-B", keyPair.getPrivate());

        assertNotEquals(entry1.hash(), entry2.hash());
    }

    @Test
    void entry_hash_chains_via_previous_hash() throws Exception {
        var keyPair = ed25519KeyPair();

        var first = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of("agent-1", 1L)),
                "did:key:agent-1",
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "first",
                keyPair.getPrivate()
        );

        var second = EventLogEntry.create(
                first.hash(),
                VectorClock.of(Map.of("agent-1", 2L)),
                "did:key:agent-1",
                HybridLogicalClock.of(1001L, 0),
                EventDomain.MESSAGE,
                "DONE",
                "second",
                keyPair.getPrivate()
        );

        assertNotEquals(first.hash(), second.hash());
        assertEquals(first.hash(), second.previousHash());
    }

    private static KeyPair ed25519KeyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }
}
