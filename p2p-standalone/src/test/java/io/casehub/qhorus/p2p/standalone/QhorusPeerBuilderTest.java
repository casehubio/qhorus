package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QhorusPeerBuilderTest {

    @Test
    void builder_with_valid_identity_and_transport_creates_peer() {
        var identity = new Ed25519Identity();
        var peer = QhorusPeer.builder()
                .identity(identity.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .build();
        assertNotNull(peer);
        assertNotNull(peer.identity());
    }

    @Test
    void builder_with_null_identity_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> QhorusPeer.builder()
                        .transport(new StubTransport())
                        .discovery(new StubDiscovery())
                        .build());
    }

    @Test
    void builder_with_null_transport_throws() {
        var identity = new Ed25519Identity();
        assertThrows(IllegalArgumentException.class,
                () -> QhorusPeer.builder()
                        .identity(identity.generate())
                        .discovery(new StubDiscovery())
                        .build());
    }

    @Test
    void builder_with_custom_transport_and_no_discovery_throws() {
        var identity = new Ed25519Identity();
        assertThrows(IllegalArgumentException.class,
                () -> QhorusPeer.builder()
                        .identity(identity.generate())
                        .transport(new StubTransport())
                        .build());
    }

    @Test
    void builder_with_capabilities_stores_them() {
        var identity = new Ed25519Identity();
        var peer = QhorusPeer.builder()
                .identity(identity.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .capabilities("code-review", "testing")
                .build();
        assertEquals(List.of("code-review", "testing"), peer.capabilities());
    }


    @Test
    void builder_accepts_optional_federation_provider() {
        var identity = new Ed25519Identity();
        var peer = QhorusPeer.builder()
                             .identity(identity.generate())
                             .transport(new StubTransport())
                             .discovery(new StubDiscovery())
                             .federationProvider(new StubFederationProvider())
                             .build();
        assertNotNull(peer);
    }

    static class StubFederationProvider implements io.casehub.qhorus.p2p.api.federation.FederationProvider {
        @Override
        public void start(io.casehub.qhorus.p2p.api.identity.PeerIdentity localAnchor,
                          io.casehub.qhorus.p2p.api.federation.FederationMessageHandler handler) {}

        @Override
        public void sendMessage(io.casehub.qhorus.p2p.api.federation.AnchorEndpoint remoteAnchor,
                                io.casehub.qhorus.p2p.api.federation.FederationMessage message) {}

        @Override
        public void stop() {}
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
