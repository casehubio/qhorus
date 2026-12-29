package io.casehub.qhorus.p2p.quarkus.registry;

import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.UnknownChannelException;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@ApplicationScoped
public class ChannelTopologyRegistry {

    private record ChannelEntry(String name, ChannelTopology topology) {}

    private final ConcurrentMap<UUID, ChannelEntry> entries = new ConcurrentHashMap<>();

    public void register(UUID channelId, String name, ChannelTopology topology) {
        entries.putIfAbsent(channelId, new ChannelEntry(name, topology));
    }

    public ChannelTopology topology(UUID channelId) {
        ChannelEntry entry = entries.get(channelId);
        if (entry == null) {
            throw new UnknownChannelException(channelId);
        }
        return entry.topology();
    }

    public String channelName(UUID channelId) {
        ChannelEntry entry = entries.get(channelId);
        if (entry == null) {
            throw new UnknownChannelException(channelId);
        }
        return entry.name();
    }

    public boolean isP2P(UUID channelId) {
        ChannelEntry entry = entries.get(channelId);
        return entry != null && entry.topology() == ChannelTopology.P2P;
    }
}
