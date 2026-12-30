package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionRegistryTest {

    private EventLog controlLog;
    private Ed25519Identity identityProvider;
    private PeerIdentity identity;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        identity = identityProvider.generate();
        controlLog = new EventLog(identityProvider);
    }

    @Test
    void createCollection_appends_COLLECTION_CREATED() {
        var registry = new CollectionRegistry(controlLog);
        registry.createCollection("playbooks", CollectionSemantic.LAST_WRITE, true, "canonical-json", identity);
        var entries = controlLog.entriesForAgent(identity.did());
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).eventType()).isEqualTo("COLLECTION_CREATED");
    }

    @Test
    void findByName_returns_registered_collection() {
        var registry = new CollectionRegistry(controlLog);
        registry.createCollection("playbooks", CollectionSemantic.APPEND, true, "canonical-json", identity);
        var found = registry.findByName("playbooks");
        assertThat(found).isPresent();
        assertThat(found.get().semantic()).isEqualTo(CollectionSemantic.APPEND);
    }

    @Test
    void duplicate_create_is_idempotent() {
        var registry = new CollectionRegistry(controlLog);
        registry.createCollection("playbooks", CollectionSemantic.LAST_WRITE, true, "canonical-json", identity);
        registry.createCollection("playbooks", CollectionSemantic.LAST_WRITE, true, "canonical-json", identity);
        assertThat(controlLog.entriesForAgent(identity.did())).hasSize(1);
    }

    @Test
    void replayFrom_restores_collections() {
        var registry1 = new CollectionRegistry(controlLog);
        registry1.createCollection("playbooks", CollectionSemantic.APPEND, true, "canonical-json", identity);
        var newLog = new EventLog(identityProvider);
        var registry2 = new CollectionRegistry(newLog);
        registry2.replayFrom(controlLog);
        assertThat(registry2.findByName("playbooks")).isPresent();
        assertThat(registry2.findByName("playbooks").get().semantic()).isEqualTo(CollectionSemantic.APPEND);
    }

    @Test
    void versioned_json_payload_contains_all_fields() {
        var registry = new CollectionRegistry(controlLog);
        registry.createCollection("config", CollectionSemantic.COLLECT, false, "protobuf", identity);
        var payload = controlLog.entriesForAgent(identity.did()).get(0).payload();
        assertThat(payload).contains("\"v\":1");
        assertThat(payload).contains("\"name\":\"config\"");
        assertThat(payload).contains("\"semantic\":\"COLLECT\"");
        assertThat(payload).contains("\"audited\":false");
        assertThat(payload).contains("\"serializerType\":\"protobuf\"");
    }

    @Test
    void replay_preserves_collection_id() {
        var registry1 = new CollectionRegistry(controlLog);
        registry1.createCollection("playbooks", CollectionSemantic.APPEND, true, "canonical-json", identity);
        UUID originalId = registry1.findByName("playbooks").get().collectionId();

        var newLog    = new EventLog(identityProvider);
        var registry2 = new CollectionRegistry(newLog);
        registry2.replayFrom(controlLog);
        UUID replayedId = registry2.findByName("playbooks").get().collectionId();

        assertThat(replayedId).isEqualTo(originalId);
    }

    @Test
    void replay_concurrent_creates_keeps_lower_hlc() {
        var peerA = identityProvider.generate();
        var peerB = identityProvider.generate();

        UUID   idA      = UUID.randomUUID();
        var    hlcA     = HybridLogicalClock.of(200, 0);
        String payloadA = "{\"v\":1,\"collectionId\":\"" + idA + "\",\"name\":\"shared\",\"semantic\":\"APPEND\",\"serializerType\":\"canonical-json\",\"audited\":true}";
        var entryA = EventLogEntry.create(MerkleHash.genesis(), VectorClock.of(Map.of(peerA.did(), 1L)),
                                          peerA.did(), hlcA, EventDomain.METADATA, "COLLECTION_CREATED", payloadA, peerA.keyPair().getPrivate());

        UUID   idB      = UUID.randomUUID();
        var    hlcB     = HybridLogicalClock.of(100, 0);
        String payloadB = "{\"v\":1,\"collectionId\":\"" + idB + "\",\"name\":\"shared\",\"semantic\":\"LAST_WRITE\",\"serializerType\":\"canonical-json\",\"audited\":false}";
        var entryB = EventLogEntry.create(MerkleHash.genesis(), VectorClock.of(Map.of(peerB.did(), 1L)),
                                          peerB.did(), hlcB, EventDomain.METADATA, "COLLECTION_CREATED", payloadB, peerB.keyPair().getPrivate());

        controlLog.append(entryA);
        controlLog.append(entryB);

        var registry = new CollectionRegistry(new EventLog(identityProvider));
        registry.replayFrom(controlLog);

        var result = registry.findByName("shared").get();
        assertThat(result.collectionId()).isEqualTo(idB);
        assertThat(result.semantic()).isEqualTo(CollectionSemantic.LAST_WRITE);
    }

    @Test
    void concurrent_create_produces_single_log_entry() throws Exception {
        var registry     = new CollectionRegistry(controlLog);
        int threadCount  = 8;
        var barrier      = new CyclicBarrier(threadCount);
        var successCount = new AtomicInteger(0);

        Thread[] threads = new Thread[threadCount];
        for (int i = 0; i < threadCount; i++) {
            threads[i] = new Thread(() -> {
                try {
                    barrier.await();
                    registry.createCollection("contested", CollectionSemantic.LAST_WRITE, true, "canonical-json", identity);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            threads[i].start();
        }
        for (Thread t : threads) {
            t.join();
        }

        long eventCount = controlLog.causalOrder().stream()
                                    .filter(e -> "COLLECTION_CREATED".equals(e.eventType()))
                                    .count();
        assertThat(eventCount).isEqualTo(1);
    }


}
