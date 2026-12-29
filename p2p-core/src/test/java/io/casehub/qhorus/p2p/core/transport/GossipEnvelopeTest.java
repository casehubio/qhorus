package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GossipEnvelopeTest {

    private Ed25519Identity identity;
    private PeerIdentity agent;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        agent = identity.generate();
    }

    @Test
    void roundtrip_preserves_channelId_and_entry() {
        EventLogEntry entry = createEntry(1L, "hello");
        GossipEnvelope envelope = new GossipEnvelope("project-alpha", entry);
        byte[] bytes = envelope.serialize();
        GossipEnvelope restored = GossipEnvelope.deserialize(bytes);
        assertEquals("project-alpha", restored.channelId());
        assertEquals(entry.hash(), restored.entry().hash());
        assertEquals(entry.payload(), restored.entry().payload());
        assertEquals(entry.agentDid(), restored.entry().agentDid());
    }

    @Test
    void control_log_channelId_roundtrips() {
        EventLogEntry entry = createEntry(1L, "metadata");
        GossipEnvelope envelope = new GossipEnvelope("_control", entry);
        byte[] bytes = envelope.serialize();
        GossipEnvelope restored = GossipEnvelope.deserialize(bytes);
        assertEquals("_control", restored.channelId());
    }

    @Test
    void corrupted_bytes_throw_meaningful_error() {
        assertThrows(Exception.class, () -> GossipEnvelope.deserialize(new byte[]{0x01, 0x00}));
    }

    @Test
    void unknown_version_byte_throws() {
        byte[] data = new GossipEnvelope("ch", createEntry(1L, "test")).serialize();
        data[4] = (byte) 0xFF; // ObjectOutputStream header bytes come first, version byte is after
        assertThrows(Exception.class, () -> GossipEnvelope.deserialize(data));
    }

    @Test
    void empty_channelId_roundtrips() {
        GossipEnvelope envelope = new GossipEnvelope("", createEntry(1L, "test"));
        byte[] bytes = envelope.serialize();
        GossipEnvelope restored = GossipEnvelope.deserialize(bytes);
        assertEquals("", restored.channelId());
    }

    @Test
    void large_payload_roundtrips() {
        String largePayload = "x".repeat(100_000);
        EventLogEntry entry = createEntry(1L, largePayload);
        GossipEnvelope envelope = new GossipEnvelope("ch", entry);
        byte[] bytes = envelope.serialize();
        GossipEnvelope restored = GossipEnvelope.deserialize(bytes);
        assertEquals(largePayload, restored.entry().payload());
    }

    private EventLogEntry createEntry(long seq, String payload) {
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE, "COMMAND", payload,
                agent.keyPair().getPrivate());
    }
}
