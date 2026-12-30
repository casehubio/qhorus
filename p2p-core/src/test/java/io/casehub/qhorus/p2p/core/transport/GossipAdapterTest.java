package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class GossipAdapterTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private Map<String, EventLog> remoteLogs;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        remoteLogs = new ConcurrentHashMap<>(Map.of(
                "channel-a", new EventLog(identityProvider),
                "channel-b", new EventLog(identityProvider)));
    }

    @Test
    void gossip_entry_serializes_envelope_and_broadcasts() {
        var broadcasts = new ArrayList<TransportMessage>();
        var transport = stubTransport(broadcasts);
        var adapter = new GossipAdapter(remoteLogs, transport, identityProvider);

        var entry = createEntry(agentA, 1L, "hello");
        adapter.gossipEntry("channel-a", entry);

        assertThat(broadcasts).hasSize(1);
        assertThat(broadcasts.get(0).type()).isEqualTo("GOSSIP_ENVELOPE");
        assertThat(broadcasts.get(0).senderDid()).isEqualTo(agentA.did());
    }

    @Test
    void handle_incoming_routes_entry_to_correct_channel_log() {
        var adapter = new GossipAdapter(remoteLogs, stubTransport(new ArrayList<>()), identityProvider);
        var entry = createEntry(agentA, 1L, "hello");
        var envelope = new GossipEnvelope("channel-a", entry);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        adapter.handleIncoming(message);

        assertThat(remoteLogs.get("channel-a").size()).isEqualTo(1);
        assertThat(remoteLogs.get("channel-b").size()).isZero();
        assertThat(remoteLogs.get("channel-a").causalOrder().get(0).payload()).isEqualTo("hello");
    }

    @Test
    void handle_incoming_for_unjoined_channel_discards_silently() {
        var adapter = new GossipAdapter(remoteLogs, stubTransport(new ArrayList<>()), identityProvider);
        var entry = createEntry(agentA, 1L, "orphan");
        var envelope = new GossipEnvelope("unknown-channel", entry);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        assertDoesNotThrow(() -> adapter.handleIncoming(message));
        assertThat(remoteLogs.get("channel-a").size()).isZero();
        assertThat(remoteLogs.get("channel-b").size()).isZero();
    }

    @Test
    void handle_incoming_with_invalid_envelope_does_not_crash() {
        var adapter = new GossipAdapter(remoteLogs, stubTransport(new ArrayList<>()), identityProvider);
        var message = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1, 2, 3}, agentA.did());
        assertDoesNotThrow(() -> adapter.handleIncoming(message));
    }

    @Test
    void non_envelope_messages_are_ignored() {
        var log = new EventLog(identityProvider);
        var adapter = new GossipAdapter(Map.of("ch1", log), stubTransport(new ArrayList<>()), identityProvider);
        adapter.handleIncoming(new TransportMessage("OTHER_TYPE", new byte[0], "did:x"));
        assertThat(log.size()).isZero();
    }

    @Test
    void handle_incoming_with_tampered_signature_rejects() {
        var adapter = new GossipAdapter(remoteLogs, stubTransport(new ArrayList<>()), identityProvider);
        var entry = createEntry(agentA, 1L, "signed");
        var tampered = new EventLogEntry(
                entry.hash(), entry.previousHash(), new byte[64],
                entry.vectorClock(), entry.agentDid(), entry.timestamp(),
                entry.domain(), entry.eventType(), entry.payload());
        var envelope = new GossipEnvelope("channel-a", tampered);
        var message = new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agentA.did());

        assertDoesNotThrow(() -> adapter.handleIncoming(message));
        assertThat(remoteLogs.get("channel-a").size()).isZero();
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

    private static TransportProvider stubTransport(List<TransportMessage> broadcasts) {
        return new TransportProvider() {
            @Override public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {}
            @Override public void send(PeerInfo target, TransportMessage message) {}
            @Override public void broadcast(TransportMessage message) { broadcasts.add(message); }
            @Override public void stop() {}
        };
    }
}
