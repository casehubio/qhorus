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
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.LwwRegister;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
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
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();


    private final CollectionDescriptor descriptor;
    private final LocalStore<K, V> store;
    private final ReplicationStrategy replication;
    private final CollectionSerializer<K, V> serializer;
    private final PeerIdentity identity;
    private final EventLog eventLog;
    private final List<CollectionListener<K, V>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong sequence = new AtomicLong(0);
    private final java.util.concurrent.ConcurrentHashMap<K, HybridLogicalClock> lastWriteHlcs = new java.util.concurrent.ConcurrentHashMap<>();

    private final ThreadLocal<Boolean> inLocalWrite = ThreadLocal.withInitial(() -> Boolean.FALSE);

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
            if (store.isSelfReplicating() && !inLocalWrite.get()) {
                notifyListeners(k, v, ChangeOrigin.EXTERNAL);
            }
        });
    }

    @Override
    public void put(K key, V value) {
        inLocalWrite.set(Boolean.TRUE);
        try { store.write(key, value); }
        finally { inLocalWrite.set(Boolean.FALSE); }
        notifyListeners(key, value, ChangeOrigin.LOCAL);

        byte[] valueBytes = serializer.serializeValue(value);
        String keyStr = serializer.serializeKey(key);
        var hlc = HybridLogicalClock.of(System.currentTimeMillis(), 0);
        lastWriteHlcs.put(key, hlc);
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
        inLocalWrite.set(Boolean.TRUE);
        try { store.remove(key); }
        finally { inLocalWrite.set(Boolean.FALSE); }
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
            lastWriteHlcs.remove(key);
            notifyListeners(key, null, ChangeOrigin.REMOTE);
            return;
        }
        V incomingValue = serializer.deserializeValue(event.value());
        V existingValue = store.read(key);
        V mergedValue   = mergeBySemantics(key, existingValue, incomingValue, event);
        inLocalWrite.set(Boolean.TRUE);
        try {store.write(key, mergedValue);} finally {inLocalWrite.set(Boolean.FALSE);}
        notifyListeners(key, mergedValue, ChangeOrigin.REMOTE);
    }

    void handleRemoteChangeForTest(CollectionEvent event) {
        handleRemoteChange(event);
    }

    @SuppressWarnings("unchecked")
    private V mergeBySemantics(K key, V existingValue, V incomingValue, CollectionEvent event) {
        if (existingValue == null) {return incomingValue;}
        return switch (descriptor.semantic()) {
            case LAST_WRITE -> mergeLww(key, existingValue, incomingValue, event);
            case COLLECT -> (V) mergeOrSet((byte[]) existingValue, (byte[]) incomingValue);
            case APPEND -> (V) mergeGSet((byte[]) existingValue, (byte[]) incomingValue);
        };
    }

    private V mergeLww(K key, V existingValue, V incomingValue, CollectionEvent event) {
        HybridLogicalClock existingHlc = lastWriteHlcs.getOrDefault(key, HybridLogicalClock.of(0, 0));
        HybridLogicalClock incomingHlc = (event instanceof CollectionChange cc) ? cc.hlc() : HybridLogicalClock.of(0, 0);
        var                existingReg = new LwwRegister<>(existingValue, existingHlc, identity.did());
        var                incomingReg = new LwwRegister<>(incomingValue, incomingHlc, event.agentDid());
        var                merged      = existingReg.merge(incomingReg);
        if (merged == incomingReg) {
            lastWriteHlcs.put(key, incomingHlc);
        }
        return merged.value();
    }

    private byte[] mergeGSet(byte[] existingBytes, byte[] incomingBytes) {
        GSet<String> existing = CrdtSidecarSerializer.deserializeGSet(existingBytes);
        GSet<String> incoming = CrdtSidecarSerializer.deserializeGSet(incomingBytes);
        return CrdtSidecarSerializer.serializeGSet(existing.merge(incoming));
    }

    private byte[] mergeOrSet(byte[] existingBytes, byte[] incomingBytes) {
        OrSet<String> existing = CrdtSidecarSerializer.deserializeOrSet(existingBytes);
        OrSet<String> incoming = CrdtSidecarSerializer.deserializeOrSet(incomingBytes);
        return CrdtSidecarSerializer.serializeOrSet(existing.merge(incoming));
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
        if (!descriptor.audited() || eventLog == null) {return;}
        long       seq       = sequence.incrementAndGet();
        MerkleHash prevHash  = lastHashForAgent();
        String     eventType = changeType == ChangeType.PUT ? "COLLECTION_WRITE" : "COLLECTION_DELETE";
        String     payloadJson;
        try {
            payloadJson = MAPPER.writeValueAsString(java.util.Map.of(
                    "collection", descriptor.name(),
                    "key", keyStr,
                    "contentHash", bytesToHex(contentHash),
                    "changeType", changeType.name()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize audit payload", e);
        }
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
