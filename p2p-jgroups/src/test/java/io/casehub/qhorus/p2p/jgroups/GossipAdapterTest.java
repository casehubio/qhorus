package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GossipAdapterTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private EventLog localLog;
    private EventLog remoteLog;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        localLog = new EventLog(identityProvider);
        remoteLog = new EventLog(identityProvider);
    }

    @Test
    void gossip_serializes_and_deserializes_round_trip() {
        var adapter = new GossipAdapter(localLog, null, identityProvider);
        var entry = createEntry(agentA, 1L, "test-payload");
        localLog.append(entry);

        var remoteAdapter = new GossipAdapter(remoteLog, null, identityProvider);
        byte[] serialized = serializeViaGossip(adapter, entry);
        var message = new TransportMessage("GOSSIP_ENTRY", serialized, agentA.did());
        remoteAdapter.handleIncoming(message);

        assertEquals(1, remoteLog.size());
        assertEquals("test-payload", remoteLog.causalOrder().get(0).payload());
    }

    @Test
    void invalid_entry_rejected_on_receive() {
        var remoteAdapter = new GossipAdapter(remoteLog, null, identityProvider);
        var message = new TransportMessage("GOSSIP_ENTRY", new byte[]{1, 2, 3}, agentA.did());
        assertDoesNotThrow(() -> remoteAdapter.handleIncoming(message));
        assertEquals(0, remoteLog.size());
    }

    @Test
    void non_gossip_messages_are_ignored() {
        var adapter = new GossipAdapter(localLog, null, identityProvider);
        var message = new TransportMessage("OTHER_TYPE", new byte[0], "did:x");
        adapter.handleIncoming(message);
        assertEquals(0, localLog.size());
    }

    private EventLogEntry createEntry(PeerIdentity agent, long seq, String payload) {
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

    private byte[] serializeViaGossip(GossipAdapter adapter, EventLogEntry entry) {
        try {
            var method = GossipAdapter.class.getDeclaredMethod("serializeEntry", EventLogEntry.class);
            method.setAccessible(true);
            return (byte[]) method.invoke(null, entry);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
