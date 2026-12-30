package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.collection.JsonCollectionSerializer;
import io.casehub.qhorus.p2p.core.collection.KeyValueStore;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class QhorusPeerCollectionTest {

    private static TransportProvider noopTransport() {
        return new TransportProvider() {
            public void start(PeerInfo localPeer, Consumer<TransportMessage> handler) {}
            public void send(PeerInfo target, TransportMessage msg) {}
            public void broadcast(TransportMessage msg) {}
            public void stop() {}
        };
    }

    private static DiscoveryProvider noopDiscovery() {
        return new DiscoveryProvider() {
            public void start(PeerInfo localPeer, Consumer<PeerInfo> onJoined, Consumer<PeerInfo> onLeft) {}
            public List<PeerInfo> activePeers() { return List.of(); }
            public void stop() {}
        };
    }

    @Test
    void collection_builder_produces_working_collection() {
        var identity = new Ed25519Identity().generate();
        var peer = QhorusPeer.builder()
                .identity(identity)
                .transport(noopTransport())
                .discovery(noopDiscovery())
                .build();
        var collection = peer.<String, byte[]>collection("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(byte[].class))
                .audited(false)
                .build();
        collection.put("key", "value".getBytes());
        assertArrayEquals("value".getBytes(), collection.get("key"));
    }

    @Test
    void collection_descriptor_reflects_peer_identity() {
        var identity = new Ed25519Identity().generate();
        var peer = QhorusPeer.builder()
                .identity(identity)
                .transport(noopTransport())
                .discovery(noopDiscovery())
                .build();
        var collection = peer.<String, byte[]>collection("playbooks")
                .semantic(CollectionSemantic.APPEND)
                .store(KeyValueStore.inMemory())
                .serializer(JsonCollectionSerializer.forType(byte[].class))
                .audited(false)
                .build();
        assertEquals("playbooks", collection.descriptor().name());
        assertEquals(CollectionSemantic.APPEND, collection.descriptor().semantic());
    }
}
