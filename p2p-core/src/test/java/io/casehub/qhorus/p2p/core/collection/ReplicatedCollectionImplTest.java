package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.*;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReplicatedCollectionImplTest {

    private static final CollectionSerializer<String, byte[]> BYTE_SERIALIZER = JsonCollectionSerializer.forType(byte[].class);
    private PeerIdentity identity;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity().generate();
    }

    @Test
    void put_then_get_returns_value() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        collection.put("key1", "value1".getBytes());
        assertThat(collection.get("key1")).isEqualTo("value1".getBytes());
    }

    @Test
    void tryGet_returns_empty_for_absent_key() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        assertThat(collection.tryGet("missing")).isEmpty();
    }

    @Test
    void delete_removes_value() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        collection.put("key1", "value1".getBytes());
        collection.delete("key1");
        assertThat(collection.get("key1")).isNull();
    }

    @Test
    void descriptor_reflects_configuration() {
        var collection = CollectionBuilder.<String, byte[]>named("playbooks")
                .semantic(CollectionSemantic.APPEND)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        assertThat(collection.descriptor().name()).isEqualTo("playbooks");
        assertThat(collection.descriptor().semantic()).isEqualTo(CollectionSemantic.APPEND);
        assertThat(collection.descriptor().audited()).isFalse();
    }

    @Test
    void semantic_is_required() {
        assertThatThrownBy(() -> CollectionBuilder.<String, byte[]>named("x")
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .build())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void store_is_required() {
        assertThatThrownBy(() -> CollectionBuilder.<String, byte[]>named("x")
                .semantic(CollectionSemantic.LAST_WRITE)
                .identity(identity)
                .build())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void audited_true_with_KeyValueStore_throws() {
        assertThatThrownBy(() -> CollectionBuilder.<String, byte[]>named("x")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .audited(true)
                .build())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void self_replicating_with_explicit_replication_throws() {
        var selfReplicatingStore = new LocalStore<String, byte[]>() {
            public void write(String k, byte[] v) {}
            public byte[] read(String k) { return null; }
            public void remove(String k) {}
            public boolean isSelfReplicating() { return true; }
            public void triggerSync() {}
            public void registerChangeListener(java.util.function.BiConsumer<String, byte[]> l) {}
        };
        var dummyReplication = new ReplicationStrategy() {
            public void propagate(CollectionEvent e) {}
            public void onReceived(java.util.function.Consumer<CollectionEvent> h) {}
            public void syncPeer(io.casehub.qhorus.p2p.api.transport.PeerInfo p) {}
        };
        assertThatThrownBy(() -> CollectionBuilder.<String, byte[]>named("x")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(selfReplicatingStore)
                .replication(dummyReplication)
                .identity(identity)
                .build())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void local_put_fires_onChanged_with_LOCAL_origin() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        var received = new AtomicReference<ChangeOrigin>();
        collection.subscribe((key, value, origin) -> received.set(origin));
        collection.put("key1", "value1".getBytes());
        assertThat(received.get()).isEqualTo(ChangeOrigin.LOCAL);
    }

    @Test
    void multiple_listeners_all_receive() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        var count = new AtomicInteger(0);
        collection.subscribe((k, v, o) -> count.incrementAndGet());
        collection.subscribe((k, v, o) -> count.incrementAndGet());
        collection.subscribe((k, v, o) -> count.incrementAndGet());
        collection.put("key1", "value1".getBytes());
        assertThat(count.get()).isEqualTo(3);
    }

    @Test
    void listener_exception_does_not_block_others() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .audited(false)
                .build();
        var reached = new AtomicBoolean(false);
        collection.subscribe((k, v, o) -> { throw new RuntimeException("boom"); });
        collection.subscribe((k, v, o) -> reached.set(true));
        collection.put("key1", "value1".getBytes());
        assertThat(reached.get()).isTrue();
    }
}
