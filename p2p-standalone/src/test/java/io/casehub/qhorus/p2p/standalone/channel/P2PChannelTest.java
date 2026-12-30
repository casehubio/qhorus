package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.ChannelProtocol;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.ProtocolContext;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.standalone.enforcement.P2PProtocolEnforcer;
import io.casehub.qhorus.p2p.standalone.enforcement.ProtocolViolationException;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class P2PChannelTest {

    private Ed25519Identity identity;
    private PeerIdentity peer;
    private EventLog eventLog;
    private P2PChannel channel;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        peer = identity.generate();
        eventLog = new EventLog(identity);
        var metadata = P2PChannelMetadata.simple("test-channel", ChannelSemantic.APPEND);
        var enforcer = new P2PProtocolEnforcer(Map.of());
        channel = new P2PChannel("test-channel", metadata, eventLog, null, peer, enforcer, List::of, null);
    }

    @Test
    void name_returns_channel_id() {
        assertEquals("test-channel", channel.name());
    }

    @Test
    void semantic_returns_channel_semantic() {
        assertEquals(ChannelSemantic.APPEND, channel.semantic());
    }

    @Test
    void sendCommand_creates_message_command_entry() {
        channel.sendCommand("role:code-review", "review PR #42");

        var entries = channel.entries();
        var messageEntries = entries.stream()
                .filter(e -> e.domain() == EventDomain.MESSAGE)
                .toList();
        assertEquals(1, messageEntries.size());
        assertEquals("COMMAND", messageEntries.get(0).eventType());
        assertEquals(peer.did(), messageEntries.get(0).agentDid());

        MessagePayload payload = MessagePayload.fromJson(messageEntries.get(0).payload());
        assertEquals("role:code-review", payload.target());
        assertEquals("review PR #42", payload.content());
        assertNotNull(payload.correlationId());
    }

    @Test
    void sendCommand_auto_creates_commitment_open_entry() {
        channel.sendCommand("role:code-review", "review PR #42");

        var entries = channel.entries();
        var commitmentEntries = entries.stream()
                .filter(e -> e.domain() == EventDomain.COMMITMENT)
                .toList();
        assertEquals(1, commitmentEntries.size());
        assertEquals("STATE_CHANGE", commitmentEntries.get(0).eventType());
        assertTrue(commitmentEntries.get(0).payload().contains("OPEN"));
        assertTrue(commitmentEntries.get(0).payload().contains("role:code-review"));
    }

    @Test
    void sendQuery_creates_message_query_entry_with_commitment() {
        channel.sendQuery("role:data-analyst", "summarize Q4 results");

        var entries = channel.entries();
        var messageEntries = entries.stream()
                .filter(e -> e.domain() == EventDomain.MESSAGE)
                .toList();
        assertEquals(1, messageEntries.size());
        assertEquals("QUERY", messageEntries.get(0).eventType());

        var commitmentEntries = entries.stream()
                .filter(e -> e.domain() == EventDomain.COMMITMENT)
                .toList();
        assertEquals(1, commitmentEntries.size());
    }

    @Test
    void respond_creates_message_response_with_correlationId() {
        channel.respond("corr-123", "here is the review");

        var entries = channel.entries();
        assertEquals(1, entries.size());
        assertEquals(EventDomain.MESSAGE, entries.get(0).domain());
        assertEquals("RESPONSE", entries.get(0).eventType());

        MessagePayload payload = MessagePayload.fromJson(entries.get(0).payload());
        assertEquals("corr-123", payload.correlationId());
        assertEquals("here is the review", payload.content());
    }

    @Test
    void sendStatus_creates_message_status_entry() {
        channel.sendStatus("corr-123", "50% complete");

        var entries = channel.entries();
        assertEquals(1, entries.size());
        assertEquals("STATUS", entries.get(0).eventType());
    }

    @Test
    void decline_creates_message_decline_entry() {
        channel.decline("corr-123", "not my area");

        var entries = channel.entries();
        assertEquals(1, entries.size());
        assertEquals("DECLINE", entries.get(0).eventType());
    }

    @Test
    void dispatch_creates_entry_with_custom_domain_and_type() {
        channel.dispatch(EventDomain.DATA, "SENSOR_READING", "temp=22.5");

        var entries = channel.entries();
        assertEquals(1, entries.size());
        assertEquals(EventDomain.DATA, entries.get(0).domain());
        assertEquals("SENSOR_READING", entries.get(0).eventType());
        assertEquals("temp=22.5", entries.get(0).payload());
    }

    @Test
    void entries_signs_with_peer_private_key() {
        channel.sendCommand("role:test", "do it");

        var entries = channel.entries();
        assertFalse(entries.isEmpty());
        for (var entry : entries) {
            assertTrue(entry.verify(peer.keyPair().getPublic()));
        }
    }

    @Test
    void entries_hash_chains_correctly() {
        channel.sendCommand("role:test", "first");
        channel.respond("corr-1", "second");

        var peerEntries = eventLog.entriesForAgent(peer.did());
        for (int i = 1; i < peerEntries.size(); i++) {
            assertEquals(peerEntries.get(i - 1).hash(), peerEntries.get(i).previousHash());
        }
    }

    @Test
    void sendCommand_with_blocking_protocol_throws() {
        ChannelProtocol blockingProtocol = new ChannelProtocol() {
            @Override
            public String protocolName() { return "test-block"; }

            @Override
            public List<DispatchAdvisory> evaluate(ProtocolContext ctx) {
                return List.of(new DispatchAdvisory("test", Severity.CRITICAL, "blocked", Map.of(), null));
            }
        };
        var enforcer = new P2PProtocolEnforcer(Map.of("test-block", blockingProtocol));
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of("test-block"), null);
        var blockedChannel = new P2PChannel("ch", metadata, new EventLog(identity), null, peer, enforcer, List::of, null);

        assertThrows(ProtocolViolationException.class,
                () -> blockedChannel.sendCommand("role:test", "should fail"));
    }

    @Test
    void project_delegates_to_eventLog() {
        channel.sendCommand("role:test", "content");

        var views = channel.project(new io.casehub.qhorus.p2p.standalone.projection.MessageViewProjection("test-channel"));
        assertFalse(views.isEmpty());
        assertEquals(MessageType.COMMAND, views.get(0).type());
    }
}
