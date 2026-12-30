package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeOrigin;
import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.api.collection.CollectionDescriptor;
import io.casehub.qhorus.p2p.api.collection.CollectionEvent;
import io.casehub.qhorus.p2p.api.collection.CollectionListener;
import io.casehub.qhorus.p2p.api.collection.CollectionSerializer;
import io.casehub.qhorus.p2p.api.collection.LocalStore;
import io.casehub.qhorus.p2p.api.collection.ReplicatedCollection;
import io.casehub.qhorus.p2p.api.collection.ReplicationStrategy;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ReplicatedCollectionImpl<K, V> implements ReplicatedCollection<K, V> {

    private static final Logger LOG = Logger.getLogger(ReplicatedCollectionImpl.class.getName());

    private final CollectionDescriptor descriptor;
    private final LocalStore<K, V> store;
    private final ReplicationStrategy replication;
    private final CollectionSerializer<K, V> serializer;
    private final PeerIdentity identity;
    private final EventLog eventLog;
    private final List<CollectionListener<K, V>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong sequence = new AtomicLong(0);
    private volatile boolean inLocalWrite = false;

    ReplicatedCollectionImpl(CollectionDescriptor descriptor, LocalStore<K, V> store,
                             ReplicationStrategy replication, CollectionSerializer<K, V> serializer,
                             PeerIdentity identity, EventLog eventLog) {
        this.descriptor = descriptor;
        this.store = store;
        this.replication = replication;
        this.serializer = serializer;
        this.identity = identity;
        this.eventLog = eventLog;

        if (replication != null) {
            replication.onReceived(this::handleRemoteChange);
        }
        store.registerChangeListener((k, v) -> {
            if (store.isSelfReplicating() && !inLocalWrite) {
                notifyListeners(k, v, ChangeOrigin.EXTERNAL);
            }
        });
    }

    @Override
    public void put(K key, V value) {
        inLocalWrite = true;
        try { store.write(key, value); }
        finally { inLocalWrite = false; }
        notifyListeners(key, value, ChangeOrigin.LOCAL);

        byte[] valueBytes = serializer.serializeValue(value);
        String keyStr = serializer.serializeKey(key);
        var hlc = HybridLogicalClock.of(System.currentTimeMillis(), 0);
        byte[] contentHash = CollectionChange.computeContentHash(valueBytes);

        postAuditEvent(keyStr, contentHash, ChangeType.PUT, hlc);

        if (replication != null) {
            var unsigned = new CollectionChange(descriptor.name(), keyStr, valueBytes, ChangeType.PUT,
                    hlc, identity.did(), contentHash, new byte[0]);
            byte[] signature = sign(unsigned.signedPayload(), identity.keyPair().getPrivate());
            var change = new CollectionChange(descriptor.name(), keyStr, valueBytes, ChangeType.PUT,
                    hlc, identity.did(), contentHash, signature);
            replication.propagate(change);
        }
    }

    @Override
    public V get(K key) {
        return store.read(key);
    }

    @Override
    public Optional<V> tryGet(K key) {
        return Optional.ofNullable(store.read(key));
    }

    @Override
    public void delete(K key) {
        inLocalWrite = true;
        try { store.remove(key); }
        finally { inLocalWrite = false; }
        notifyListeners(key, null, ChangeOrigin.LOCAL);

        String keyStr = serializer.serializeKey(key);
        var hlc = HybridLogicalClock.of(System.currentTimeMillis(), 0);
        byte[] contentHash = CollectionChange.computeContentHash(new byte[0]);

        postAuditEvent(keyStr, contentHash, ChangeType.DELETE, hlc);

        if (replication != null) {
            var unsigned = new CollectionChange(descriptor.name(), keyStr, new byte[0], ChangeType.DELETE,
                    hlc, identity.did(), contentHash, new byte[0]);
            byte[] signature = sign(unsigned.signedPayload(), identity.keyPair().getPrivate());
            var change = new CollectionChange(descriptor.name(), keyStr, new byte[0], ChangeType.DELETE,
                    hlc, identity.did(), contentHash, signature);
            replication.propagate(change);
        }
    }

    @Override
    public void subscribe(CollectionListener<K, V> listener) {
        listeners.add(listener);
    }

    @Override
    public CollectionDescriptor descriptor() {
        return descriptor;
    }

    private void handleRemoteChange(CollectionEvent event) {
        K key = serializer.deserializeKey(event.key());
        if (event.changeType() == ChangeType.DELETE) {
            store.remove(key);
            notifyListeners(key, null, ChangeOrigin.REMOTE);
        } else {
            V value = serializer.deserializeValue(event.value());
            store.write(key, value);
            notifyListeners(key, value, ChangeOrigin.REMOTE);
        }
    }

    private void notifyListeners(K key, V value, ChangeOrigin origin) {
        for (var listener : listeners) {
            try {
                listener.onChanged(key, value, origin);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "CollectionListener threw", e);
            }
        }
    }

    private void postAuditEvent(String keyStr, byte[] contentHash, ChangeType changeType, HybridLogicalClock hlc) {
        if (!descriptor.audited() || eventLog == null) return;
        long seq = sequence.incrementAndGet();
        MerkleHash prevHash = lastHashForAgent();
        String eventType = changeType == ChangeType.PUT ? "COLLECTION_WRITE" : "COLLECTION_DELETE";
        String payloadJson = "{\"collection\":\"" + descriptor.name()
                + "\",\"key\":\"" + keyStr
                + "\",\"contentHash\":\"" + bytesToHex(contentHash)
                + "\",\"changeType\":\"" + changeType.name() + "\"}";
        var entry = EventLogEntry.create(prevHash, VectorClock.of(Map.of(identity.did(), seq)),
                identity.did(), hlc, EventDomain.DATA, eventType, payloadJson, identity.keyPair().getPrivate());
        eventLog.append(entry);
    }

    private MerkleHash lastHashForAgent() {
        var chain = eventLog.entriesForAgent(identity.did());
        if (chain.isEmpty()) return MerkleHash.genesis();
        return chain.get(chain.size() - 1).hash();
    }

    private static String bytesToHex(byte[] bytes) {
        var sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static byte[] sign(byte[] data, PrivateKey key) {
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initSign(key);
            sig.update(data);
            return sig.sign();
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }
}
