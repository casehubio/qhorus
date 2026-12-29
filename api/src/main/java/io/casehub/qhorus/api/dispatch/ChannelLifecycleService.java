package io.casehub.qhorus.api.dispatch;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.gateway.ChannelRef;

import java.util.UUID;

public interface ChannelLifecycleService {

    ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                            ChannelTopology topology, ChannelOptions options);

    ChannelRef join(String name);

    void leave(UUID channelId);

    void close(UUID channelId);
}
