package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.CollectionDescriptor;
import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.collection.CollectionSerializer;
import io.casehub.qhorus.p2p.api.collection.LocalStore;
import io.casehub.qhorus.p2p.api.collection.ReplicatedCollection;
import io.casehub.qhorus.p2p.api.collection.ReplicationStrategy;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.log.EventLog;

public class CollectionBuilder<K, V> {

    private final String name;
    private CollectionSemantic semantic;
    private LocalStore<K, V> store;
    private ReplicationStrategy replication;
    private CollectionSerializer<K, V> serializer;
    private boolean audited = true;
    private PeerIdentity identity;
    private EventLog eventLog;
    private java.util.function.Consumer<BuiltCollectionRecord> onBuildCallback;

    private CollectionBuilder(String name) {
        this.name = name;
    }

    public static <K, V> CollectionBuilder<K, V> named(String name) {
        return new CollectionBuilder<>(name);
    }

    public CollectionBuilder<K, V> semantic(CollectionSemantic semantic) {
        this.semantic = semantic;
        return this;
    }

    public CollectionBuilder<K, V> store(LocalStore<K, V> store) {
        this.store = store;
        return this;
    }

    public CollectionBuilder<K, V> replication(ReplicationStrategy replication) {
        this.replication = replication;
        return this;
    }

    public CollectionBuilder<K, V> serializer(CollectionSerializer<K, V> serializer) {
        this.serializer = serializer;
        return this;
    }

    public CollectionBuilder<K, V> audited(boolean audited) {
        this.audited = audited;
        return this;
    }

    public CollectionBuilder<K, V> identity(PeerIdentity identity) {
        this.identity = identity;
        return this;
    }

    public CollectionBuilder<K, V> eventLog(EventLog eventLog) {
        this.eventLog = eventLog;
        return this;
    }

    public CollectionBuilder<K, V> onBuild(java.util.function.Consumer<BuiltCollectionRecord> callback) {
        this.onBuildCallback = callback;
        return this;
    }


    @SuppressWarnings("unchecked")
    public ReplicatedCollection<K, V> build() {
        if (semantic == null) throw new IllegalStateException("semantic is required");
        if (store == null) throw new IllegalStateException("store is required");
        if (identity == null) throw new IllegalStateException("identity is required");
        if (audited && store instanceof KeyValueStore)
            throw new IllegalStateException("audited collections require a durable LocalStore — KeyValueStore is in-memory");
        if (store.isSelfReplicating() && replication != null)
            throw new IllegalStateException("self-replicating stores handle their own sync — explicit replication creates double-sync");
        if (serializer == null)
            throw new IllegalStateException("serializer is required — use JsonCollectionSerializer.forType(YourType.class) or provide a custom CollectionSerializer");
        var descriptor = new CollectionDescriptor(name, semantic, audited);
        var collection = new ReplicatedCollectionImpl<>(descriptor, store, replication, serializer, identity, eventLog);
        if (onBuildCallback != null) {
            GossipReplicationStrategy gossipStrategy = (replication instanceof GossipReplicationStrategy gs) ? gs : null;
            onBuildCallback.accept(new BuiltCollectionRecord(collection, descriptor, gossipStrategy));
        }
        return collection;
    }
}
