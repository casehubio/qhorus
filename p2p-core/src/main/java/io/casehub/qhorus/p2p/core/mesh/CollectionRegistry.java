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
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();


    private final EventLog controlLog;
    private final Map<String, CollectionCreatedEvent> collections = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong(0);

    public CollectionRegistry(EventLog controlLog) {
        this.controlLog = controlLog;
    }

    public void createCollection(String name, CollectionSemantic semantic, boolean audited,
                                 String serializerType, PeerIdentity creator) {
        UUID               collectionId = UUID.randomUUID();
        HybridLogicalClock hlc          = HybridLogicalClock.of(System.currentTimeMillis(), 0);
        var                event        = new CollectionCreatedEvent(collectionId, name, semantic, audited, serializerType, creator.did(), hlc);
        var                existing     = collections.putIfAbsent(name, event);
        if (existing != null) {return;}

        long       seq      = sequence.incrementAndGet();
        MerkleHash prevHash = lastHashForAgent(creator.did());
        String     payload;
        try {
            payload = MAPPER.writeValueAsString(java.util.Map.of(
                    "v", 1,
                    "collectionId", collectionId.toString(),
                    "name", name,
                    "semantic", semantic.name(),
                    "serializerType", serializerType,
                    "audited", audited));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize collection payload", e);
        }
        var entry = EventLogEntry.create(prevHash, VectorClock.of(Map.of(creator.did(), seq)),
                                         creator.did(), hlc, EventDomain.METADATA, "COLLECTION_CREATED", payload, creator.keyPair().getPrivate());
        controlLog.append(entry);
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
        String  payload         = entry.payload();
        String  name            = extractJsonString(payload, "name");
        String  semanticStr     = extractJsonString(payload, "semantic");
        boolean audited         = payload.contains("\"audited\":true");
        String  serializerType  = extractJsonString(payload, "serializerType");
        String  collectionIdStr = extractJsonString(payload, "collectionId");
        if (name != null && semanticStr != null) {
            UUID collectionId = collectionIdStr != null
                                ? UUID.fromString(collectionIdStr)
                                : UUID.nameUUIDFromBytes(entry.hash().bytes());
            var event = new CollectionCreatedEvent(collectionId, name,
                                                   CollectionSemantic.valueOf(semanticStr), audited,
                                                   serializerType != null ? serializerType : "canonical-json",
                                                   entry.agentDid(), entry.timestamp());
            collections.compute(name, (k, existing) -> {
                if (existing == null) {return event;}
                return event.timestamp().compareTo(existing.timestamp()) < 0 ? event : existing;
            });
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
