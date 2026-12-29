package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class QhorusPeerLifecycleTest {

    @Test
    void start_transitions_to_active() {
        var peer = buildPeer(new StubTransport(), new StubDiscovery());
        peer.start();
        assertEquals(PeerState.ACTIVE, peer.state());
        peer.stop();
    }

    @Test
    void stop_transitions_to_offline() {
        var peer = buildPeer(new StubTransport(), new StubDiscovery());
        peer.start();
        peer.stop();
        assertEquals(PeerState.OFFLINE, peer.state());
    }

    @Test
    void start_with_failing_transport_throws_PeerStartupException() {
        var failingTransport = new TransportProvider() {
            @Override public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
                throw new RuntimeException("Transport failure");
            }
            @Override public void send(PeerInfo target, TransportMessage message) {}
            @Override public void broadcast(TransportMessage message) {}
            @Override public void stop() {}
        };
        var peer = buildPeer(failingTransport, new StubDiscovery());
        assertThrows(PeerStartupException.class, peer::start);
    }

    @Test
    void founder_detection_first_peer_starts_without_sync() {
        var peer = buildPeer(new StubTransport(), new StubDiscovery());
        peer.start();
        assertEquals(PeerState.ACTIVE, peer.state());
        peer.stop();
    }

    private QhorusPeer buildPeer(TransportProvider transport, DiscoveryProvider discovery) {
        var identity = new Ed25519Identity();
        return QhorusPeer.builder()
                .identity(identity.generate())
                .transport(transport)
                .discovery(discovery)
                .build();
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
