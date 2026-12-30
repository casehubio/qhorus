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

import static org.junit.jupiter.api.Assertions.*;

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
