package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public class CollectionRegistry {

    private final EventLog controlLog;
    private final Map<String, CollectionCreatedEvent> collections = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong(0);

    public CollectionRegistry(EventLog controlLog) {
        this.controlLog = controlLog;
    }

    public void createCollection(String name, CollectionSemantic semantic, boolean audited,
                                 String serializerType, PeerIdentity creator) {
        if (collections.containsKey(name)) return;
        long seq = sequence.incrementAndGet();
        MerkleHash prevHash = lastHashForAgent(creator.did());
        String payload = "{\"v\":1,\"name\":\"" + name + "\",\"semantic\":\"" + semantic.name()
                + "\",\"serializerType\":\"" + serializerType + "\",\"audited\":" + audited + "}";
        var entry = EventLogEntry.create(prevHash, VectorClock.of(Map.of(creator.did(), seq)),
                creator.did(), HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.METADATA, "COLLECTION_CREATED", payload, creator.keyPair().getPrivate());
        controlLog.append(entry);
        var event = new CollectionCreatedEvent(UUID.randomUUID(), name, semantic, audited, serializerType, creator.did());
        collections.putIfAbsent(name, event);
    }

    public Optional<CollectionCreatedEvent> findByName(String name) {
        return Optional.ofNullable(collections.get(name));
    }

    public List<CollectionCreatedEvent> allCollections() {
        return List.copyOf(collections.values());
    }

    public void replayFrom(EventLog log) {
        for (EventLogEntry entry : log.causalOrder()) {
            if ("COLLECTION_CREATED".equals(entry.eventType())) {
                parseAndRegister(entry);
            }
        }
    }

    private void parseAndRegister(EventLogEntry entry) {
        String payload = entry.payload();
        String name = extractJsonString(payload, "name");
        String semanticStr = extractJsonString(payload, "semantic");
        boolean audited = payload.contains("\"audited\":true");
        String serializerType = extractJsonString(payload, "serializerType");
        if (name != null && semanticStr != null) {
            var event = new CollectionCreatedEvent(UUID.randomUUID(), name,
                    CollectionSemantic.valueOf(semanticStr), audited,
                    serializerType != null ? serializerType : "canonical-json", entry.agentDid());
            collections.putIfAbsent(name, event);
        }
    }

    private static String extractJsonString(String json, String key) {
        String prefix = "\"" + key + "\":\"";
        int start = json.indexOf(prefix);
        if (start < 0) return null;
        start += prefix.length();
        int end = json.indexOf("\"", start);
        return end > start ? json.substring(start, end) : null;
    }

    private MerkleHash lastHashForAgent(String agentDid) {
        var chain = controlLog.entriesForAgent(agentDid);
        if (chain.isEmpty()) return MerkleHash.genesis();
        return chain.get(chain.size() - 1).hash();
    }
}
