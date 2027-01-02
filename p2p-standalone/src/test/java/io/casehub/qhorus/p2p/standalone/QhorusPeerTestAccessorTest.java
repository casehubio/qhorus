package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class QhorusPeerTestAccessorTest {

    private QhorusPeer peer;

    @BeforeEach
    void setUp() {
        peer = QhorusPeer.builder()
                .identity(new Ed25519Identity().generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .build();
        peer.start();
    }

    @AfterEach
    void tearDown() { peer.stop(); }

    @Test
    void channelLogForTest_returns_log_for_existing_channel() {
        peer.createChannel("test-ch", ChannelSemantic.APPEND);
        assertNotNull(peer.channelLogForTest("test-ch"));
    }

    @Test
    void channelLogForTest_returns_null_for_unknown_channel() {
        assertNull(peer.channelLogForTest("nonexistent"));
    }

    @Test
    void controlLogForTest_returns_non_null_after_start() {
        assertNotNull(peer.controlLogForTest());
    }

    static class StubTransport implements TransportProvider {
        public void start(PeerInfo p, Consumer<TransportMessage> h) {}
        public void send(PeerInfo t, TransportMessage m) {}
        public void broadcast(TransportMessage m) {}
        public void stop() {}
    }

    static class StubDiscovery implements DiscoveryProvider {
        public void start(PeerInfo p, Consumer<PeerInfo> j, Consumer<PeerInfo> l) {}
        public List<PeerInfo> activePeers() { return List.of(); }
        public void stop() {}
    }
}
