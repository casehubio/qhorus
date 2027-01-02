package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.collection.ReplicatedCollection;
import io.casehub.qhorus.p2p.core.collection.GossipReplicationStrategy;
import io.casehub.qhorus.p2p.core.collection.JsonCollectionSerializer;
import io.casehub.qhorus.p2p.core.collection.KeyValueStore;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionSimulatorTest {

    private SimulatedNetwork network;

    @BeforeEach
    void setUp() {
        network = new SimulatedNetwork();
    }

    @AfterEach
    void tearDown() {
        network.stopAll();
    }

    @Test
    void S1_7_concurrent_CRDT_puts_converge() {
        network.addPeer("alice", "agent");
        network.addPeer("bob", "agent");
        network.addPeer("carol", "agent");
        network.startAll();

        var sharedIdentity = new Ed25519Identity();

        // each peer creates a LWW collection with gossip replication via its own transport
        for (String name : new String[]{"alice", "bob", "carol"}) {
            var transport = network.transport(name);
            var peer = network.peer(name);
            var strategy = new GossipReplicationStrategy(
                    transport, peer.identity().did(), sharedIdentity);
            peer.<String, String>collection("config")
                    .semantic(CollectionSemantic.LAST_WRITE)
                    .store(KeyValueStore.inMemory())
                    .serializer(JsonCollectionSerializer.forType(String.class))
                    .replication(strategy)
                    .audited(false)
                    .build();
        }

        // concurrent writes to different keys
        getCollection(network, "alice").put("db.host", "pg-1");
        getCollection(network, "bob").put("db.port", "5432");
        getCollection(network, "carol").put("db.name", "casehub");
        network.deliverAll();

        // P9: all peers should see all three keys
        for (String name : new String[]{"alice", "bob", "carol"}) {
            var coll = getCollection(network, name);
            assertThat(coll.get("db.host"))
                    .as("peer %s db.host", name).isEqualTo("pg-1");
            assertThat(coll.get("db.port"))
                    .as("peer %s db.port", name).isEqualTo("5432");
            assertThat(coll.get("db.name"))
                    .as("peer %s db.name", name).isEqualTo("casehub");
        }
    }

    @SuppressWarnings("unchecked")
    private static ReplicatedCollection<String, String> getCollection(
            SimulatedNetwork network, String peerName) {
        return (ReplicatedCollection<String, String>)
                network.peer(peerName).registeredCollections().get("config");
    }
}
