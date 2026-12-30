package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.collection.ReplicatedCollection;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.collection.JsonCollectionSerializer;
import io.casehub.qhorus.p2p.core.collection.KeyValueStore;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QhorusPeerCollectionWiringTest {

    private QhorusPeer peer;

    @BeforeEach
    void setUp() {
        var identity = new Ed25519Identity();
        peer = QhorusPeer.builder()
                .identity(identity.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .build();
        peer.start();
    }

    @AfterEach
    void tearDown() {
        peer.stop();
    }

    @Test
    void collection_built_via_peer_is_tracked() {
        peer.<String, String>collection("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(String.class))
                .audited(false)
                .build();
        assertTrue(peer.registeredCollections().containsKey("config"));
    }

    @Test
    void collection_built_via_peer_posts_collection_created() {
        peer.<String, String>collection("playbooks")
                .semantic(CollectionSemantic.APPEND)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(String.class))
                .audited(false)
                .build();
        assertTrue(peer.registeredCollectionNames().contains("playbooks"));
    }

    @Test
    void two_collections_both_registered() {
        peer.<String, String>collection("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(String.class))
                .audited(false)
                .build();
        peer.<String, String>collection("policies")
                .semantic(CollectionSemantic.COLLECT)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(String.class))
                .audited(false)
                .build();
        assertEquals(2, peer.registeredCollections().size());
        assertTrue(peer.registeredCollections().containsKey("config"));
        assertTrue(peer.registeredCollections().containsKey("policies"));
    }

    @Test
    void built_collection_is_functional() {
        ReplicatedCollection<String, String> coll = peer.<String, String>collection("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(String.class))
                .audited(false)
                .build();
        coll.put("deploy.yaml", "runbook-v1");
        assertEquals("runbook-v1", coll.get("deploy.yaml"));
    }

    @Test
    void collection_change_for_unknown_collection_does_not_crash() {
        var msg = new TransportMessage("COLLECTION_CHANGE", new byte[]{1, 2, 3}, "did:key:zSomeone");
        assertDoesNotThrow(() -> peer.handleIncomingForTest(msg));
    }

    @Test
    void collection_change_routes_to_registered_strategy() {
        var identity   = new Ed25519Identity();
        var senderPeer = identity.generate();
        var strategy = new io.casehub.qhorus.p2p.core.collection.GossipReplicationStrategy(
                new StubTransport(), peer.identity().did(), identity);
        peer.<String, String>collection("config")
            .semantic(CollectionSemantic.LAST_WRITE)
            .store(KeyValueStore.inMemory())
            .serializer(JsonCollectionSerializer.forType(String.class))
            .replication(strategy)
            .audited(false)
            .build();
        byte[] value = JsonCollectionSerializer.forType(String.class).serializeValue("test-value");
        byte[] hash  = io.casehub.qhorus.p2p.core.collection.CollectionChange.computeContentHash(value);
        var unsigned = new io.casehub.qhorus.p2p.core.collection.CollectionChange(
                "config", "key1", value, io.casehub.qhorus.p2p.api.collection.ChangeType.PUT,
                io.casehub.qhorus.p2p.core.clock.HybridLogicalClock.of(1000, 0),
                senderPeer.did(), hash, new byte[0]);
        byte[] sig = signBytes(unsigned.signedPayload(), senderPeer);
        var signed = new io.casehub.qhorus.p2p.core.collection.CollectionChange(
                "config", "key1", value, io.casehub.qhorus.p2p.api.collection.ChangeType.PUT,
                io.casehub.qhorus.p2p.core.clock.HybridLogicalClock.of(1000, 0),
                senderPeer.did(), hash, sig);
        var envelope = new io.casehub.qhorus.p2p.core.collection.CollectionEnvelope(signed);
        var msg      = new TransportMessage("COLLECTION_CHANGE", envelope.serialize(), senderPeer.did());
        peer.handleIncomingForTest(msg);
        @SuppressWarnings("unchecked")
    var coll = (io.casehub.qhorus.p2p.api.collection.ReplicatedCollection<String, String>) peer.registeredCollections().get("config");
    assertEquals("test-value", coll.get("key1"));
    }

    private byte[] signBytes(byte[] data, io.casehub.qhorus.p2p.api.identity.PeerIdentity p) {
        try {
            var sig = java.security.Signature.getInstance("Ed25519");
            sig.initSign(p.keyPair().getPrivate());
            sig.update(data);
            return sig.sign();
        } catch (Exception e) {throw new RuntimeException(e);}
    }


    static class StubTransport implements TransportProvider {
        @Override public void start(PeerInfo p, Consumer<TransportMessage> h) {}
        @Override public void send(PeerInfo t, TransportMessage m) {}
        @Override public void broadcast(TransportMessage m) {}
        @Override public void stop() {}
    }

    static class StubDiscovery implements DiscoveryProvider {
        @Override public void start(PeerInfo p, Consumer<PeerInfo> j, Consumer<PeerInfo> l) {}
        @Override public List<PeerInfo> activePeers() { return List.of(); }
        @Override public void stop() {}
    }
}
