package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.api.collection.CollectionEvent;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.GeneralSecurityException;
import java.security.Signature;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GossipReplicationStrategyTest {

    private Ed25519Identity identityProvider;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
    }

    @Test
    void propagate_broadcasts_as_COLLECTION_CHANGE() {
        var identity = identityProvider.generate();
        var sent = new AtomicReference<TransportMessage>();
        TransportProvider transport = stubTransport(sent);
        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider);

        var change = signedChange("playbooks", "deploy.yaml", "content".getBytes(), identity);
        strategy.propagate(change);

        assertThat(sent.get()).isNotNull();
        assertThat(sent.get().type()).isEqualTo("COLLECTION_CHANGE");
    }

    @Test
    void onReceived_handler_fires_for_valid_change() {
        var identity = identityProvider.generate();
        TransportProvider transport = stubTransport(new AtomicReference<>());
        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider);
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);

        var change = signedChange("playbooks", "deploy.yaml", "content".getBytes(), identity);
        var envelope = new CollectionEnvelope((CollectionChange) change);
        var msg = new TransportMessage("COLLECTION_CHANGE", envelope.serialize(), identity.did());
        strategy.handleIncoming(msg);

        assertThat(received.get()).isNotNull();
        assertThat(received.get().key()).isEqualTo("deploy.yaml");
    }

    @Test
    void content_hash_mismatch_silently_dropped() {
        var identity = identityProvider.generate();
        TransportProvider transport = stubTransport(new AtomicReference<>());
        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider);
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);

        var hlc = HybridLogicalClock.of(1000L, 0);
        var badChange = new CollectionChange("playbooks", "deploy.yaml", "content".getBytes(),
                ChangeType.PUT, hlc, identity.did(),
                new byte[]{0, 0, 0}, // wrong hash
                new byte[]{1, 2, 3});
        var envelope = new CollectionEnvelope(badChange);
        var msg = new TransportMessage("COLLECTION_CHANGE", envelope.serialize(), identity.did());
        strategy.handleIncoming(msg);

        assertThat(received.get()).isNull();
    }

    @Test
    void unknown_message_type_ignored() {
        var identity = identityProvider.generate();
        TransportProvider transport = stubTransport(new AtomicReference<>());
        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider);
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);

        var msg = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1, 2, 3}, identity.did());
        strategy.handleIncoming(msg);

        assertThat(received.get()).isNull();
    }

    @Test
    void fanout_sends_to_subset_when_peers_exceed_limit() {
        var identity       = identityProvider.generate();
        var sentTargets    = new java.util.concurrent.CopyOnWriteArrayList<io.casehub.qhorus.p2p.api.transport.PeerInfo>();
        var broadcastCount = new java.util.concurrent.atomic.AtomicInteger(0);
        TransportProvider transport = new TransportProvider() {
            public void start(io.casehub.qhorus.p2p.api.transport.PeerInfo localPeer, java.util.function.Consumer<TransportMessage> handler) {}

            public void send(io.casehub.qhorus.p2p.api.transport.PeerInfo target, TransportMessage msg)                                      {sentTargets.add(target);}

            public void broadcast(TransportMessage msg)                                                                                      {broadcastCount.incrementAndGet();}

            public void stop()                                                                                                               {}
        };

        var peers = java.util.List.of(
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z1", "127.0.0.1", 7001, java.util.List.of()),
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z2", "127.0.0.1", 7002, java.util.List.of()),
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z3", "127.0.0.1", 7003, java.util.List.of()),
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z4", "127.0.0.1", 7004, java.util.List.of()),
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z5", "127.0.0.1", 7005, java.util.List.of()));
        io.casehub.qhorus.p2p.api.transport.DiscoveryProvider discovery = new io.casehub.qhorus.p2p.api.transport.DiscoveryProvider() {
            public void start(io.casehub.qhorus.p2p.api.transport.PeerInfo localPeer,
                              java.util.function.Consumer<io.casehub.qhorus.p2p.api.transport.PeerInfo> onJoined,
                              java.util.function.Consumer<io.casehub.qhorus.p2p.api.transport.PeerInfo> onLeft) {}

            public java.util.List<io.casehub.qhorus.p2p.api.transport.PeerInfo> activePeers() {return peers;}

            public void stop()                                                                {}
        };

        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider, discovery);
        var change   = signedChange("playbooks", "deploy.yaml", "content".getBytes(), identity);
        strategy.propagate(change);

        assertThat(broadcastCount.get()).isZero();
        assertThat(sentTargets).hasSize(GossipReplicationStrategy.DEFAULT_FANOUT);
    }

    @Test
    void fanout_broadcasts_when_peers_within_limit() {
        var identity       = identityProvider.generate();
        var broadcastCount = new java.util.concurrent.atomic.AtomicInteger(0);
        TransportProvider transport = new TransportProvider() {
            public void start(io.casehub.qhorus.p2p.api.transport.PeerInfo localPeer, java.util.function.Consumer<TransportMessage> handler) {}

            public void send(io.casehub.qhorus.p2p.api.transport.PeerInfo target, TransportMessage msg)                                      {}

            public void broadcast(TransportMessage msg)                                                                                      {broadcastCount.incrementAndGet();}

            public void stop()                                                                                                               {}
        };

        var peers = java.util.List.of(
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z1", "127.0.0.1", 7001, java.util.List.of()),
                new io.casehub.qhorus.p2p.api.transport.PeerInfo("did:key:z2", "127.0.0.1", 7002, java.util.List.of()));
        io.casehub.qhorus.p2p.api.transport.DiscoveryProvider discovery = new io.casehub.qhorus.p2p.api.transport.DiscoveryProvider() {
            public void start(io.casehub.qhorus.p2p.api.transport.PeerInfo localPeer,
                              java.util.function.Consumer<io.casehub.qhorus.p2p.api.transport.PeerInfo> onJoined,
                              java.util.function.Consumer<io.casehub.qhorus.p2p.api.transport.PeerInfo> onLeft) {}

            public java.util.List<io.casehub.qhorus.p2p.api.transport.PeerInfo> activePeers() {return peers;}

            public void stop()                                                                {}
        };

        var strategy = new GossipReplicationStrategy(transport, identity.did(), identityProvider, discovery);
        var change   = signedChange("playbooks", "deploy.yaml", "content".getBytes(), identity);
        strategy.propagate(change);

        assertThat(broadcastCount.get()).isEqualTo(1);
    }


    private static CollectionEvent signedChange(String collection, String key, byte[] value,
                                                io.casehub.qhorus.p2p.api.identity.PeerIdentity identity) {
        var hlc = HybridLogicalClock.of(System.currentTimeMillis(), 0);
        byte[] contentHash = CollectionChange.computeContentHash(value);
        var unsigned = new CollectionChange(collection, key, value, ChangeType.PUT,
                hlc, identity.did(), contentHash, new byte[0]);
        byte[] signedPayload = unsigned.signedPayload();
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initSign(identity.keyPair().getPrivate());
            sig.update(signedPayload);
            byte[] signature = sig.sign();
            return new CollectionChange(collection, key, value, ChangeType.PUT,
                    hlc, identity.did(), contentHash, signature);
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }

    private static TransportProvider stubTransport(AtomicReference<TransportMessage> capture) {
        return new TransportProvider() {
            public void start(io.casehub.qhorus.p2p.api.transport.PeerInfo localPeer, java.util.function.Consumer<TransportMessage> handler) {}
            public void send(io.casehub.qhorus.p2p.api.transport.PeerInfo target, TransportMessage msg) {}
            public void broadcast(TransportMessage msg) { capture.set(msg); }
            public void stop() {}
        };
    }
}
