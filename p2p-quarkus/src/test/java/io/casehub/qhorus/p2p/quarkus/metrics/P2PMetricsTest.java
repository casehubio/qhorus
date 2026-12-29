package io.casehub.qhorus.p2p.quarkus.metrics;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class P2PMetricsTest {

    private QhorusPeer peer;
    private DiscoveryProvider discovery;
    private MeterRegistry registry;
    private P2PMetrics metrics;

    @BeforeEach
    void setUp() {
        peer = Mockito.mock(QhorusPeer.class);
        discovery = Mockito.mock(DiscoveryProvider.class);
        registry = new SimpleMeterRegistry();
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        when(discovery.activePeers()).thenReturn(List.of());
        metrics = new P2PMetrics(peer, discovery, registry);
    }

    @Test
    void dispatch_counter_increments() {
        metrics.recordDispatch();
        metrics.recordDispatch();

        assertEquals(2.0, registry.counter("qhorus.p2p.dispatches").count());
    }

    @Test
    void active_peers_gauge_reflects_discovery() {
        when(discovery.activePeers()).thenReturn(List.of(
                new PeerInfo("did:key:a", "h1", 7800, List.of()),
                new PeerInfo("did:key:b", "h2", 7800, List.of())));

        double value = registry.get("qhorus.p2p.peers.active").gauge().value();
        assertEquals(2.0, value);
    }

    @Test
    void channels_gauge_reflects_peer_channels() {
        when(peer.channels()).thenReturn(List.of());
        double value = registry.get("qhorus.p2p.channels").gauge().value();
        assertEquals(0.0, value);
    }

    @Test
    void peer_state_gauge_is_one_when_active() {
        when(peer.state()).thenReturn(PeerState.ACTIVE);
        double value = registry.get("qhorus.p2p.peer.active").gauge().value();
        assertEquals(1.0, value);
    }

    @Test
    void peer_state_gauge_is_zero_when_offline() {
        when(peer.state()).thenReturn(PeerState.OFFLINE);
        double value = registry.get("qhorus.p2p.peer.active").gauge().value();
        assertEquals(0.0, value);
    }
}
