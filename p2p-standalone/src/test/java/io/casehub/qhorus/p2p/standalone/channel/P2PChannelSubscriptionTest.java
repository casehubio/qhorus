package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.standalone.enforcement.P2PProtocolEnforcer;
import io.casehub.qhorus.p2p.standalone.message.P2PMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class P2PChannelSubscriptionTest {

    private Ed25519Identity identity;
    private PeerIdentity peer;
    private P2PChannel channel;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        peer = identity.generate();
        var eventLog = new EventLog(identity);
        var metadata = P2PChannelMetadata.simple("test-channel", ChannelSemantic.APPEND);
        var enforcer = new P2PProtocolEnforcer(Map.of());
        channel = new P2PChannel("test-channel", metadata, eventLog, null, peer, enforcer, List::of, null);
    }

    @Test
    void subscribeMessages_delivers_P2PMessage_for_message_domain_entries() {
        var received = new CopyOnWriteArrayList<P2PMessage>();
        channel.subscribeMessages(received::add);
        channel.sendCommand("role:test", "do it");

        assertEquals(1, received.size());
        assertEquals("COMMAND", received.get(0).eventType());
        assertEquals("do it", received.get(0).payload().content());
        assertEquals(peer.did(), received.get(0).sender());
        assertNotNull(received.get(0).timestamp());
    }

    @Test
    void subscribeMessages_ignores_commitment_domain_entries() {
        var received = new CopyOnWriteArrayList<P2PMessage>();
        channel.subscribeMessages(received::add);
        channel.createCommitment("did:key:zObligor");

        assertTrue(received.isEmpty());
    }

    @Test
    void subscribe_delivers_all_entries_including_commitments() {
        var received = new CopyOnWriteArrayList<EventLogEntry>();
        channel.subscribe(received::add);
        channel.sendCommand("role:test", "do it");

        assertEquals(2, received.size());
        assertEquals(EventDomain.MESSAGE, received.get(0).domain());
        assertEquals(EventDomain.COMMITMENT, received.get(1).domain());
    }

    @Test
    void subscribe_delivers_generic_dispatch_entries() {
        var received = new CopyOnWriteArrayList<EventLogEntry>();
        channel.subscribe(received::add);
        channel.dispatch(EventDomain.DATA, "SENSOR", "temp=22");

        assertEquals(1, received.size());
        assertEquals(EventDomain.DATA, received.get(0).domain());
    }

    @Test
    void multiple_message_subscribers_all_receive_events() {
        var received1 = new CopyOnWriteArrayList<P2PMessage>();
        var received2 = new CopyOnWriteArrayList<P2PMessage>();
        channel.subscribeMessages(received1::add);
        channel.subscribeMessages(received2::add);
        channel.respond("corr-1", "response");

        assertEquals(1, received1.size());
        assertEquals(1, received2.size());
    }

    @Test
    void subscribeMessages_delivers_response_with_correct_correlationId() {
        var received = new CopyOnWriteArrayList<P2PMessage>();
        channel.subscribeMessages(received::add);
        channel.respond("corr-abc", "done");

        assertEquals(1, received.size());
        assertEquals("RESPONSE", received.get(0).eventType());
        assertEquals("corr-abc", received.get(0).payload().correlationId());
    }
}
