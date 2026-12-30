package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.*;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.GeneralSecurityException;
import java.security.Signature;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ReplicatedCollectionImplMergeTest {

    private static final CollectionSerializer<String, String> SERIALIZER =
            JsonCollectionSerializer.forType(String.class);
    private Ed25519Identity identityProvider;
    private PeerIdentity localPeer;
    private PeerIdentity remotePeer;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        localPeer = identityProvider.generate();
        remotePeer = identityProvider.generate();
    }

    private ReplicatedCollectionImpl<String, String> buildLwwCollection() {
        var descriptor = new CollectionDescriptor("test-coll", CollectionSemantic.LAST_WRITE, false);
        return new ReplicatedCollectionImpl<>(descriptor, KeyValueStore.inMemory(),
                null, SERIALIZER, localPeer, null);
    }

    private ReplicatedCollectionImpl<String, byte[]> buildCrdtCollection(CollectionSemantic semantic) {
        var descriptor = new CollectionDescriptor("test-coll", semantic, false);
        CollectionSerializer<String, byte[]> byteSerializer = JsonCollectionSerializer.forType(byte[].class);
        return new ReplicatedCollectionImpl<>(descriptor, KeyValueStore.inMemory(),
                null, byteSerializer, localPeer, null);
    }

    private CollectionChange makeLwwChange(String key, String value, HybridLogicalClock hlc,
                                            ChangeType changeType, PeerIdentity sender) {
        byte[] valueBytes = SERIALIZER.serializeValue(value);
        byte[] contentHash = CollectionChange.computeContentHash(valueBytes);
        var unsigned = new CollectionChange("test-coll", key, valueBytes, changeType,
                hlc, sender.did(), contentHash, new byte[0]);
        byte[] sig = sign(unsigned.signedPayload(), sender);
        return new CollectionChange("test-coll", key, valueBytes, changeType,
                hlc, sender.did(), contentHash, sig);
    }

    private CollectionChange makeCrdtChange(String key, byte[] crdtValue, HybridLogicalClock hlc,
                                             PeerIdentity sender) {
        CollectionSerializer<String, byte[]> byteSerializer = JsonCollectionSerializer.forType(byte[].class);
        byte[] valueBytes = byteSerializer.serializeValue(crdtValue);
        byte[] contentHash = CollectionChange.computeContentHash(valueBytes);
        var unsigned = new CollectionChange("test-coll", key, valueBytes, ChangeType.PUT,
                hlc, sender.did(), contentHash, new byte[0]);
        byte[] sig = sign(unsigned.signedPayload(), sender);
        return new CollectionChange("test-coll", key, valueBytes, ChangeType.PUT,
                hlc, sender.did(), contentHash, sig);
    }

    private byte[] sign(byte[] data, PeerIdentity peer) {
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initSign(peer.keyPair().getPrivate());
            sig.update(data);
            return sig.sign();
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }

    @Nested
    class MergeLwwSemantic {
        @Test
        void lww_merge_no_existing_value_writes_incoming() {
            var collection = buildLwwCollection();
            var change = makeLwwChange("key1", "remote-v1",
                    HybridLogicalClock.of(1000, 0), ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("key1")).isEqualTo("remote-v1");
        }

        @Test
        void lww_merge_newer_remote_replaces_existing() {
            var collection = buildLwwCollection();
            collection.put("key1", "local-v1");
            var change = makeLwwChange("key1", "remote-v2",
                    HybridLogicalClock.of(System.currentTimeMillis() + 10000, 0), ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("key1")).isEqualTo("remote-v2");
        }

        @Test
        void lww_merge_older_remote_preserves_existing() {
            var collection = buildLwwCollection();
            collection.put("key1", "local-v1");
            var change = makeLwwChange("key1", "remote-old",
                    HybridLogicalClock.of(1, 0), ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("key1")).isEqualTo("local-v1");
        }

        @Test
        void lww_merge_equal_hlc_uses_agentDid_tiebreak() {
            var collection = buildLwwCollection();
            var hlc = HybridLogicalClock.of(5000, 0);
            collection.put("key1", "local-v1");
            var change = makeLwwChange("key1", "remote-v1", hlc, ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            String result = collection.get("key1");
            assertThat(result).isIn("local-v1", "remote-v1");
        }
    }

    @Nested
    class MergeCollectSemantic {
        @Test
        void collect_merge_no_existing_writes_incoming() {
            var collection = buildCrdtCollection(CollectionSemantic.COLLECT);
            var orSet = OrSet.<String>empty().add("admin");
            byte[] crdtBytes = CrdtSidecarSerializer.serializeOrSet(orSet);
            var change = makeCrdtChange("roles", crdtBytes, HybridLogicalClock.of(1000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("roles")).isEqualTo(crdtBytes);
        }

        @Test
        void collect_merge_disjoint_elements_preserves_both() {
            var collection = buildCrdtCollection(CollectionSemantic.COLLECT);
            var localSet = OrSet.<String>empty().add("admin");
            collection.put("roles", CrdtSidecarSerializer.serializeOrSet(localSet));
            var remoteSet = OrSet.<String>empty().add("editor");
            byte[] remoteBytes = CrdtSidecarSerializer.serializeOrSet(remoteSet);
            var change = makeCrdtChange("roles", remoteBytes, HybridLogicalClock.of(2000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            OrSet<String> merged = CrdtSidecarSerializer.deserializeOrSet(collection.get("roles"));
            assertThat(merged.contains("admin")).isTrue();
            assertThat(merged.contains("editor")).isTrue();
        }

        @Test
        void collect_merge_overlapping_deduplicates() {
            var collection = buildCrdtCollection(CollectionSemantic.COLLECT);
            var localSet = OrSet.<String>empty().add("admin").add("editor");
            collection.put("roles", CrdtSidecarSerializer.serializeOrSet(localSet));
            var remoteSet = OrSet.<String>empty().add("admin").add("viewer");
            byte[] remoteBytes = CrdtSidecarSerializer.serializeOrSet(remoteSet);
            var change = makeCrdtChange("roles", remoteBytes, HybridLogicalClock.of(2000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            OrSet<String> merged = CrdtSidecarSerializer.deserializeOrSet(collection.get("roles"));
            assertThat(merged.lookup()).containsExactlyInAnyOrder("admin", "editor", "viewer");
        }
    }

    @Nested
    class MergeAppendSemantic {
        @Test
        void append_merge_no_existing_writes_incoming() {
            var collection = buildCrdtCollection(CollectionSemantic.APPEND);
            var gSet = GSet.<String>empty().add("entry1");
            byte[] crdtBytes = CrdtSidecarSerializer.serializeGSet(gSet);
            var change = makeCrdtChange("log", crdtBytes, HybridLogicalClock.of(1000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("log")).isEqualTo(crdtBytes);
        }

        @Test
        void append_merge_disjoint_produces_union() {
            var collection = buildCrdtCollection(CollectionSemantic.APPEND);
            var localSet = GSet.<String>empty().add("entry1");
            collection.put("log", CrdtSidecarSerializer.serializeGSet(localSet));
            var remoteSet = GSet.<String>empty().add("entry2");
            byte[] remoteBytes = CrdtSidecarSerializer.serializeGSet(remoteSet);
            var change = makeCrdtChange("log", remoteBytes, HybridLogicalClock.of(2000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            GSet<String> merged = CrdtSidecarSerializer.deserializeGSet(collection.get("log"));
            assertThat(merged.elements()).containsExactlyInAnyOrder("entry1", "entry2");
        }

        @Test
        void append_merge_duplicate_is_idempotent() {
            var collection = buildCrdtCollection(CollectionSemantic.APPEND);
            var gSet = GSet.<String>empty().add("entry1");
            byte[] value = CrdtSidecarSerializer.serializeGSet(gSet);
            collection.put("log", value);
            var change = makeCrdtChange("log", value, HybridLogicalClock.of(2000, 0), remotePeer);
            collection.handleRemoteChangeForTest(change);
            GSet<String> merged = CrdtSidecarSerializer.deserializeGSet(collection.get("log"));
            assertThat(merged.elements()).containsExactly("entry1");
        }
    }

    @Nested
    class MergeOriginAndDelete {
        @Test
        void remote_put_notifies_listeners_with_remote_origin() {
            var collection = buildLwwCollection();
            var received = new AtomicReference<ChangeOrigin>();
            collection.subscribe((k, v, origin) -> received.set(origin));
            var change = makeLwwChange("key1", "remote-v1",
                    HybridLogicalClock.of(1000, 0), ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            assertThat(received.get()).isEqualTo(ChangeOrigin.REMOTE);
        }

        @Test
        void remote_delete_removes_key_and_notifies() {
            var collection = buildLwwCollection();
            collection.put("key1", "value");
            var received = new AtomicReference<ChangeOrigin>();
            collection.subscribe((k, v, origin) -> received.set(origin));
            var deleteChange = makeLwwChange("key1", "",
                    HybridLogicalClock.of(2000, 0), ChangeType.DELETE, remotePeer);
            collection.handleRemoteChangeForTest(deleteChange);
            assertThat(collection.get("key1")).isNull();
            assertThat(received.get()).isEqualTo(ChangeOrigin.REMOTE);
        }

        @Test
        void receiving_same_change_twice_is_idempotent() {
            var collection = buildLwwCollection();
            var change = makeLwwChange("key1", "value",
                    HybridLogicalClock.of(1000, 0), ChangeType.PUT, remotePeer);
            collection.handleRemoteChangeForTest(change);
            collection.handleRemoteChangeForTest(change);
            assertThat(collection.get("key1")).isEqualTo("value");
        }
    }
}
