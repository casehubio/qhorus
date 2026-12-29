package io.casehub.qhorus.p2p.quarkus.health;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class P2PHealthCheckTest {

    private QhorusPeer peer;
    private DiscoveryProvider discovery;

    @BeforeEach
    void setUp() {
        peer = Mockito.mock(QhorusPeer.class);
        discovery = Mockito.mock(DiscoveryProvider.class);
    }

    @Test
    void transport_health_up_when_active() {
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        when(discovery.activePeers()).thenReturn(List.of(
                new PeerInfo("did:key:abc", "localhost", 7800, List.of())));

        var check = new P2PTransportHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.UP, response.getStatus());
        assertEquals("p2p-transport", response.getName());
        assertEquals(1L, response.getData().get().get("peers"));
    }

    @Test
    void transport_health_down_when_not_active() {
        when(peer.state()).thenReturn(PeerState.OFFLINE);
        when(discovery.activePeers()).thenReturn(List.of());

        var check = new P2PTransportHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
        assertEquals("OFFLINE", response.getData().get().get("state"));
    }

    @Test
    void transport_health_includes_peer_count() {
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        var peers = List.of(
                new PeerInfo("did:key:a", "h1", 7800, List.of()),
                new PeerInfo("did:key:b", "h2", 7800, List.of()));
        when(discovery.activePeers()).thenReturn(peers);

        var check = new P2PTransportHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(2L, response.getData().get().get("peers"));
    }

    @Test
    void mesh_health_up_when_active_and_has_peers() {
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        when(discovery.activePeers()).thenReturn(List.of(
                new PeerInfo("did:key:abc", "localhost", 7800, List.of())));

        var check = new P2PMeshHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.UP, response.getStatus());
        assertEquals("p2p-mesh", response.getName());
    }

    @Test
    void mesh_health_down_when_active_but_no_peers() {
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        when(discovery.activePeers()).thenReturn(List.of());

        var check = new P2PMeshHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
        assertEquals(0L, response.getData().get().get("peers"));
    }

    @Test
    void mesh_health_down_when_not_active() {
        when(peer.state()).thenReturn(PeerState.JOINING);
        when(discovery.activePeers()).thenReturn(List.of());

        var check = new P2PMeshHealth(peer, discovery);
        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
        assertEquals("JOINING", response.getData().get().get("state"));
    }
}
