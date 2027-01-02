package io.casehub.qhorus.p2p.tor;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TorDiscoveryTest {

    private StubTorRuntime runtime;

    @BeforeEach
    void setUp() {
        runtime = new StubTorRuntime();
    }

    @Test
    void implementsDiscoveryProvider() {
        var discovery = new TorDiscovery(runtime, List.of());
        assertInstanceOf(DiscoveryProvider.class, discovery);
    }

    @Test
    void activePeersEmptyBeforeStart() {
        var discovery = new TorDiscovery(runtime, List.of());
        assertTrue(discovery.activePeers().isEmpty());
    }

    @Test
    void bootstrapPeersSeedOnStart() {
        var discovery = new TorDiscovery(runtime, List.of("boot1.onion:9080", "boot2.onion:9080"));
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        discovery.start(local, peer -> {}, peer -> {});
        assertEquals(2, discovery.activePeers().size());
    }

    @Test
    void addPeerNotifiesJoinCallback() {
        var discovery = new TorDiscovery(runtime, List.of());
        var joined = new ArrayList<PeerInfo>();
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        discovery.start(local, joined::add, peer -> {});

        PeerInfo newPeer = new PeerInfo("did:key:z6new", "new.onion", 9080, List.of());
        discovery.addPeer(newPeer);
        assertEquals(1, joined.size());
        assertEquals("did:key:z6new", joined.get(0).did());
    }

    @Test
    void removePeerNotifiesLeftCallback() {
        var discovery = new TorDiscovery(runtime, List.of());
        var left = new ArrayList<PeerInfo>();
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        discovery.start(local, peer -> {}, left::add);

        PeerInfo peer = new PeerInfo("did:key:z6gone", "gone.onion", 9080, List.of());
        discovery.addPeer(peer);
        discovery.removePeer("gone.onion");
        assertEquals(1, left.size());
    }

    @Test
    void stopClearsPeers() {
        var discovery = new TorDiscovery(runtime, List.of("boot.onion:9080"));
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        discovery.start(local, peer -> {}, peer -> {});
        assertFalse(discovery.activePeers().isEmpty());
        discovery.stop();
        assertTrue(discovery.activePeers().isEmpty());
    }

    @Test
    void duplicateAddPeerNoSecondCallback() {
        var discovery = new TorDiscovery(runtime, List.of());
        var joined = new ArrayList<PeerInfo>();
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        discovery.start(local, joined::add, peer -> {});

        PeerInfo peer = new PeerInfo("did:key:z6dup", "dup.onion", 9080, List.of());
        discovery.addPeer(peer);
        discovery.addPeer(peer);
        assertEquals(1, joined.size());
    }
}
