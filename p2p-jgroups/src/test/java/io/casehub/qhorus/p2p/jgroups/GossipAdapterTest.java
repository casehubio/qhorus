package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.transport.GossipEnvelope;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class GossipAdapterTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private EventLog channelALog;
    private EventLog channelBLog;
    private Map<String, EventLog> localLogs;
    private Map<String, EventLog> remoteLogs;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        channelALog = new EventLog(identityProvider);
        channelBLog = new EventLog(identityProvider);
        localLogs = new ConcurrentHashMap<>(Map.of("channel-a", channelALog, "channel-b", channelBLog));
        remoteLogs = new ConcurrentHashMap<>(Map.of(
                "channel-a", new EventLog(identityProvider),
                "channel-b", new EventLog(identityProvider)));
    }

    @Test
    void handleIncoming_routes_entry_to_correct_channel_log() {
        var adapter = new GossipAdapter(remoteLogs, null, identityProvider);
        var entry = createEntry(agentA, 1L, "hello");
        var envelope = new GossipEnvelope("channel-a", entry);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        adapter.handleIncoming(message);

        assertEquals(1, remoteLogs.get("channel-a").size());
        assertEquals(0, remoteLogs.get("channel-b").size());
        assertEquals("hello", remoteLogs.get("channel-a").causalOrder().get(0).payload());
    }

    @Test
    void handleIncoming_for_unjoined_channel_discards_silently() {
        var adapter = new GossipAdapter(remoteLogs, null, identityProvider);
        var entry = createEntry(agentA, 1L, "orphan");
        var envelope = new GossipEnvelope("unknown-channel", entry);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        assertDoesNotThrow(() -> adapter.handleIncoming(message));
        assertEquals(0, remoteLogs.get("channel-a").size());
        assertEquals(0, remoteLogs.get("channel-b").size());
    }

    @Test
    void handleIncoming_with_invalid_envelope_does_not_crash() {
        var adapter = new GossipAdapter(remoteLogs, null, identityProvider);
        var message = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1, 2, 3}, agentA.did());
        assertDoesNotThrow(() -> adapter.handleIncoming(message));
    }

    @Test
    void non_envelope_messages_are_ignored() {
        var adapter = new GossipAdapter(localLogs, null, identityProvider);
        var message = new TransportMessage("OTHER_TYPE", new byte[0], "did:x");
        adapter.handleIncoming(message);
        assertEquals(0, channelALog.size());
    }

    @Test
    void handleIncoming_with_invalid_signature_rejects_within_eventLog() {
        var adapter = new GossipAdapter(remoteLogs, null, identityProvider);
        var entry = createEntry(agentA, 1L, "signed");
        var tampered = new EventLogEntry(
                entry.hash(), entry.previousHash(), new byte[64],
                entry.vectorClock(), entry.agentDid(), entry.timestamp(),
                entry.domain(), entry.eventType(), entry.payload());
        var envelope = new GossipEnvelope("channel-a", tampered);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        assertDoesNotThrow(() -> adapter.handleIncoming(message));
        assertEquals(0, remoteLogs.get("channel-a").size());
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
}
