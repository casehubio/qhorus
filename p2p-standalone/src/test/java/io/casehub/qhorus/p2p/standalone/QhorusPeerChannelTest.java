package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class QhorusPeerChannelTest {

    private QhorusPeer peer;

    @BeforeEach
    void setUp() {
        var identity = new Ed25519Identity();
        peer = QhorusPeer.builder()
                .identity(identity.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .capabilities("code-review")
                .build();
        peer.start();
    }

    @AfterEach
    void tearDown() {
        peer.stop();
    }

    @Test
    void createChannel_returns_usable_channel() {
        P2PChannel channel = peer.createChannel("project-alpha", ChannelSemantic.APPEND);
        assertNotNull(channel);
        assertEquals("project-alpha", channel.name());
        assertEquals(ChannelSemantic.APPEND, channel.semantic());
    }

    @Test
    void createChannel_allows_sending_messages() {
        P2PChannel channel = peer.createChannel("project-alpha", ChannelSemantic.APPEND);
        channel.sendCommand("role:code-review", "review this");

        var entries = channel.entries();
        var messageEntries = entries.stream()
                .filter(e -> e.domain() == EventDomain.MESSAGE)
                .toList();
        assertEquals(1, messageEntries.size());
        assertEquals("COMMAND", messageEntries.get(0).eventType());
    }

    @Test
    void join_known_channel_returns_channel() {
        peer.createChannel("project-alpha", ChannelSemantic.APPEND);
        P2PChannel joined = peer.join("project-alpha");
        assertNotNull(joined);
        assertEquals("project-alpha", joined.name());
    }

    @Test
    void join_unknown_channel_throws_ChannelNotFoundException() {
        assertThrows(ChannelNotFoundException.class,
                () -> peer.join("nonexistent"));
    }

    @Test
    void leave_removes_local_handle_but_channel_is_rejoinable() {
        P2PChannel original = peer.createChannel("temp-channel", ChannelSemantic.APPEND);
        original.sendCommand("role:test", "before leave");
        peer.leave("temp-channel");
        P2PChannel rejoined = peer.join("temp-channel");
        assertNotNull(rejoined);
        assertNotSame(original, rejoined);
    }

    @Test
    void isAddressedToMe_matches_peer_did() {
        var payload = new MessagePayload(peer.identity().did(), "corr", "content", java.util.Map.of());
        assertTrue(peer.isAddressedToMe(payload));
    }

    @Test
    void isAddressedToMe_matches_role_capability() {
        var payload = new MessagePayload("role:code-review", "corr", "content", java.util.Map.of());
        assertTrue(peer.isAddressedToMe(payload));
    }

    @Test
    void isAddressedToMe_rejects_unmatched_target() {
        var payload = new MessagePayload("role:unknown", "corr", "content", java.util.Map.of());
        assertFalse(peer.isAddressedToMe(payload));
    }

    @Test
    void isAddressedToMe_rejects_null_target() {
        var payload = new MessagePayload(null, "corr", "content", java.util.Map.of());
        assertFalse(peer.isAddressedToMe(payload));
    }

    static class StubTransport implements TransportProvider {
        @Override public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {}
        @Override public void send(PeerInfo target, TransportMessage message) {}
        @Override public void broadcast(TransportMessage message) {}
        @Override public void stop() {}
    }

    static class StubDiscovery implements DiscoveryProvider {
        @Override public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {}
        @Override public List<PeerInfo> activePeers() { return List.of(); }
        @Override public void stop() {}
    }
}
