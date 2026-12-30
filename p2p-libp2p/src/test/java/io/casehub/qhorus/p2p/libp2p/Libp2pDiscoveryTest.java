package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Libp2pDiscoveryTest {

    @Test
    void active_peers_before_start_returns_empty() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);

        assertThat(discovery.activePeers()).isEmpty();
    }

    @Test
    void stop_clears_peer_list() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);
        discovery.onPeerConnected(new PeerInfo("did:key:test-a", "/ip4/1.2.3.4/tcp/4001", 0, List.of()));

        assertThat(discovery.activePeers()).hasSize(1);

        discovery.stop();

        assertThat(discovery.activePeers()).isEmpty();
    }

    @Test
    void on_peer_connected_fires_join_callback() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);
        var joined = new CopyOnWriteArrayList<PeerInfo>();

        discovery.start(new PeerInfo("did:key:local", "", 0, List.of()), joined::add, p -> {});

        var peer = new PeerInfo("did:key:test-a", "/ip4/1.2.3.4/tcp/4001", 0, List.of());
        discovery.onPeerConnected(peer);

        assertThat(joined).hasSize(1);
        assertThat(joined.get(0).did()).isEqualTo("did:key:test-a");
    }

    @Test
    void on_peer_disconnected_fires_leave_callback() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);
        var left = new CopyOnWriteArrayList<PeerInfo>();

        discovery.start(new PeerInfo("did:key:local", "", 0, List.of()), p -> {}, left::add);

        var peer = new PeerInfo("did:key:test-a", "/ip4/1.2.3.4/tcp/4001", 0, List.of());
        discovery.onPeerConnected(peer);
        discovery.onPeerDisconnected(peer);

        assertThat(left).hasSize(1);
        assertThat(discovery.activePeers()).isEmpty();
    }

    @Test
    void duplicate_connect_does_not_duplicate_peer() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);
        var joined = new CopyOnWriteArrayList<PeerInfo>();

        discovery.start(new PeerInfo("did:key:local", "", 0, List.of()), joined::add, p -> {});

        var peer = new PeerInfo("did:key:test-a", "/ip4/1.2.3.4/tcp/4001", 0, List.of());
        discovery.onPeerConnected(peer);
        discovery.onPeerConnected(peer);

        assertThat(joined).hasSize(1);
        assertThat(discovery.activePeers()).hasSize(1);
    }

    @Test
    void start_with_no_bootstrap_peers_does_not_throw() {
        var transport = Libp2pTransport.builder().build();
        var discovery = new Libp2pDiscovery(transport);

        discovery.start(new PeerInfo("did:key:local", "", 0, List.of()), p -> {}, p -> {});

        assertThat(discovery.activePeers()).isEmpty();
    }

    @Test
    void start_with_all_unreachable_bootstrap_throws() {
        var transport = Libp2pTransport.builder()
                .bootstrapPeers("/ip4/192.0.2.1/tcp/9999/p2p/QmFake")
                .build();
        var discovery = new Libp2pDiscovery(transport);

        assertThatThrownBy(() ->
                discovery.start(new PeerInfo("did:key:local", "", 0, List.of()), p -> {}, p -> {}))
                .isInstanceOf(IllegalStateException.class);
    }
}
