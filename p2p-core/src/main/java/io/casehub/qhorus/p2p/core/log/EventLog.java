package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.serde.P2PSerialization;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class EventLog {

    private final Map<String, List<EventLogEntry>> agentChains = new ConcurrentHashMap<>();
    private final PeerIdentityProvider identityProvider;
    private final String localDid;
    private final List<Consumer<EventLogEntry>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<EquivocationProof>> equivocationListeners = new CopyOnWriteArrayList<>();

    public EventLog(PeerIdentityProvider identityProvider) {
        this(identityProvider, "");
    }

    public EventLog(PeerIdentityProvider identityProvider, String localDid) {
        this.identityProvider = identityProvider;
        this.localDid = localDid;
    }

    public void addListener(Consumer<EventLogEntry> listener) {
        listeners.add(listener);
    }

    public void addEquivocationListener(Consumer<EquivocationProof> listener) {
        equivocationListeners.add(listener);
    }

    public AppendResult append(EventLogEntry entry) {
        if (!verifyHashIntegrity(entry) || !verifySignature(entry)) {
            return AppendResult.rejected(entry);
        }

        EquivocationProof proof = detectEquivocation(entry);
        if (proof != null) {
            for (var listener : equivocationListeners) {
                listener.accept(proof);
            }
            return AppendResult.equivocation(entry, proof);
        }

        AppendResult[] result = new AppendResult[1];
        agentChains.compute(entry.agentDid(), (did, chain) -> {
            if (chain == null) {
                if (!entry.previousHash().equals(MerkleHash.genesis())) {
                    result[0] = AppendResult.rejected(entry);
                    return null;
                }
                chain = new CopyOnWriteArrayList<>();
            } else if (!chain.isEmpty()) {
                EventLogEntry last = chain.get(chain.size() - 1);
                if (!entry.previousHash().equals(last.hash())) {
                    result[0] = AppendResult.rejected(entry);
                    return chain;
                }
            }
            chain.add(entry);
            result[0] = AppendResult.accepted(entry);
            return chain;
        });

        if (result[0].status() == AppendResult.Status.ACCEPTED) {
            for (var listener : listeners) {
                listener.accept(entry);
            }
        }
        return result[0];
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
        for (List<EventLogEntry> chain : agentChains.values()) {
            allEntries.addAll(List.copyOf(chain));
        }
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
        List<EventLogEntry> chain = agentChains.get(agentDid);
        return chain == null ? List.of() : List.copyOf(chain);
    }

    private boolean verifyHashIntegrity(EventLogEntry entry) {
        MerkleHash recomputed = recomputeHash(entry);
        return recomputed.equals(entry.hash());
    }

    private boolean verifySignature(EventLogEntry entry) {
        PublicKey publicKey = identityProvider.resolvePublicKey(entry.agentDid());
        return entry.verify(publicKey);
    }

    private EquivocationProof detectEquivocation(EventLogEntry entry) {
        List<EventLogEntry> chain = agentChains.get(entry.agentDid());
        if (chain == null || chain.isEmpty()) {
            return null;
        }

        for (int i = 0; i < chain.size(); i++) {
            if (chain.get(i).hash().equals(entry.previousHash())) {
                if (i + 1 < chain.size()) {
                    EventLogEntry existing = chain.get(i + 1);
                    if (!existing.hash().equals(entry.hash())) {
                        return new EquivocationProof(
                                entry.agentDid(),
                                entry.previousHash(),
                                existing,
                                entry,
                                localDid);
                    }
                }
                return null;
            }
        }

        if (entry.previousHash().equals(MerkleHash.genesis())
                && !chain.get(0).hash().equals(entry.hash())) {
            return new EquivocationProof(
                    entry.agentDid(),
                    MerkleHash.genesis(),
                    chain.get(0),
                    entry,
                    localDid);
        }
        return null;
    }

    private static MerkleHash recomputeHash(EventLogEntry entry) {
        byte[] prevBytes = entry.previousHash().bytes();
        byte[] clockBytes = P2PSerialization.serializeVectorClock(entry.vectorClock());
        byte[] didBytes = entry.agentDid().getBytes(StandardCharsets.UTF_8);
        byte[] tsBytes = P2PSerialization.serializeHlc(entry.timestamp());
        byte[] domainBytes = entry.domain().name().getBytes(StandardCharsets.UTF_8);
        byte[] typeBytes = entry.eventType().getBytes(StandardCharsets.UTF_8);
        byte[] payloadBytes = entry.payload().getBytes(StandardCharsets.UTF_8);

        return MerkleHash.of(prevBytes, clockBytes, didBytes, tsBytes, domainBytes, typeBytes, payloadBytes);
    }
}
