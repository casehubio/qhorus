package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.*;

public class EventLog {

    private final Map<String, List<EventLogEntry>> agentChains = new LinkedHashMap<>();
    private final PeerIdentityProvider identityProvider;

    public EventLog(PeerIdentityProvider identityProvider) {
        this.identityProvider = identityProvider;
    }

    public void append(EventLogEntry entry) {
        verify(entry);
        agentChains.computeIfAbsent(entry.agentDid(), k -> new ArrayList<>())
                .add(entry);
    }

    public int size() {
        return agentChains.values().stream().mapToInt(List::size).sum();
    }

    public <S> S project(EventLogProjection<S> projection) {
        S state = projection.identity();
        for (EventLogEntry entry : causalOrder()) {
            state = projection.apply(state, entry);
        }
        return state;
    }

    public List<EventLogEntry> causalOrder() {
        var allEntries = new ArrayList<EventLogEntry>();
        agentChains.values().forEach(allEntries::addAll);
        allEntries.sort((a, b) -> {
            if (a.vectorClock().happensBefore(b.vectorClock())) return -1;
            if (b.vectorClock().happensBefore(a.vectorClock())) return 1;
            int hlcCmp = a.timestamp().compareTo(b.timestamp());
            if (hlcCmp != 0) return hlcCmp;
            return a.agentDid().compareTo(b.agentDid());
        });
        return Collections.unmodifiableList(allEntries);
    }

    public List<EventLogEntry> entriesForAgent(String agentDid) {
        return Collections.unmodifiableList(
                agentChains.getOrDefault(agentDid, List.of()));
    }

    private void verify(EventLogEntry entry) {
        verifyHashIntegrity(entry);
        verifySignature(entry);
        verifyChainContinuity(entry);
    }

    private void verifyHashIntegrity(EventLogEntry entry) {
        MerkleHash recomputed = recomputeHash(entry);
        if (!recomputed.equals(entry.hash())) {
            throw new IllegalArgumentException(
                    "Entry hash does not match recomputed hash — content has been tampered with");
        }
    }

    private void verifySignature(EventLogEntry entry) {
        PublicKey publicKey = identityProvider.resolvePublicKey(entry.agentDid());
        if (!entry.verify(publicKey)) {
            throw new IllegalArgumentException(
                    "Entry signature verification failed for agent: " + entry.agentDid());
        }
    }

    private void verifyChainContinuity(EventLogEntry entry) {
        List<EventLogEntry> chain = agentChains.get(entry.agentDid());
        if (chain == null || chain.isEmpty()) {
            if (!entry.previousHash().equals(MerkleHash.genesis())) {
                throw new IllegalArgumentException(
                        "First entry for agent must chain from genesis hash");
            }
        } else {
            EventLogEntry last = chain.get(chain.size() - 1);
            if (!entry.previousHash().equals(last.hash())) {
                throw new IllegalArgumentException(
                        "Entry previousHash does not match last entry hash in agent chain");
            }
        }
    }

    private static MerkleHash recomputeHash(EventLogEntry entry) {
        byte[] prevBytes = entry.previousHash().bytes();
        byte[] clockBytes = serializeVectorClock(entry.vectorClock());
        byte[] didBytes = entry.agentDid().getBytes(StandardCharsets.UTF_8);
        byte[] tsBytes = serializeHlc(entry.timestamp());
        byte[] domainBytes = entry.domain().name().getBytes(StandardCharsets.UTF_8);
        byte[] typeBytes = entry.eventType().getBytes(StandardCharsets.UTF_8);
        byte[] payloadBytes = entry.payload().getBytes(StandardCharsets.UTF_8);

        return MerkleHash.of(prevBytes, clockBytes, didBytes, tsBytes, domainBytes, typeBytes, payloadBytes);
    }

    private static byte[] serializeVectorClock(VectorClock clock) {
        var entries = clock.entries().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .toList();
        int size = entries.stream().mapToInt(e -> 4 + e.getKey().length() + 8).sum();
        ByteBuffer buf = ByteBuffer.allocate(size);
        for (var e : entries) {
            byte[] keyBytes = e.getKey().getBytes(StandardCharsets.UTF_8);
            buf.putInt(keyBytes.length);
            buf.put(keyBytes);
            buf.putLong(e.getValue());
        }
        return buf.array();
    }

    private static byte[] serializeHlc(HybridLogicalClock hlc) {
        return ByteBuffer.allocate(12)
                .putLong(hlc.physicalMs())
                .putInt(hlc.logicalCounter())
                .array();
    }
}
