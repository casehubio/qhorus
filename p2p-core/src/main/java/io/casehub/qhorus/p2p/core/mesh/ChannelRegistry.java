package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.api.channel.ChannelSemantic;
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

public class ChannelRegistry {

    private final EventLog controlLog;
    private final Map<String, ChannelCreatedEvent> channels = new ConcurrentHashMap<>();
    private final Map<UUID, ChannelCreatedEvent>   channelsById = new ConcurrentHashMap<>();

    private final AtomicLong sequence = new AtomicLong(0);

    public ChannelRegistry(EventLog controlLog) {
        this.controlLog = controlLog;
    }

    public void createChannel(String name, ChannelSemantic semantic, PeerIdentity creator) {
        if (channels.containsKey(name)) {
            return;
        }

        long       seq      = sequence.incrementAndGet();
        MerkleHash prevHash = lastHashForAgent(creator.did());

        var entry = EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(creator.did(), seq)),
                creator.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.METADATA,
                "CHANNEL_CREATED",
                name + "|" + semantic.name(),
                creator.keyPair().getPrivate()
                                        );

        controlLog.append(entry);
        UUID channelId = UUID.randomUUID();
        var  event     = new ChannelCreatedEvent(channelId, name, semantic, creator.did());
        channels.putIfAbsent(name, event);
        channelsById.putIfAbsent(channelId, event);
    }

    public Optional<ChannelCreatedEvent> findByName(String name) {
        return Optional.ofNullable(channels.get(name));
    }

    public Optional<ChannelCreatedEvent> findById(UUID id) {
        return Optional.ofNullable(channelsById.get(id));
    }


    public List<ChannelCreatedEvent> allChannels() {
        return List.copyOf(channels.values());
    }

    public void replayFrom(EventLog log) {
        for (EventLogEntry entry : log.causalOrder()) {
            if ("CHANNEL_CREATED".equals(entry.eventType())) {
                String[] parts = entry.payload().split("\\|", 2);
                if (parts.length == 2) {
                    UUID channelId = UUID.randomUUID();
                    var  event     = new ChannelCreatedEvent(channelId, parts[0], ChannelSemantic.valueOf(parts[1]), entry.agentDid());
                    channels.putIfAbsent(parts[0], event);
                    channelsById.putIfAbsent(channelId, event);
                }
            }
        }
    }

    private MerkleHash lastHashForAgent(String agentDid) {
        var chain = controlLog.entriesForAgent(agentDid);
        if (chain.isEmpty()) return MerkleHash.genesis();
        return chain.get(chain.size() - 1).hash();
    }
}
