package io.casehub.qhorus.api.dispatch;

import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChannelQueryService {

    Optional<ChannelRef> resolve(String channelNameOrId);

    ChannelTopology topology(UUID channelId);

    List<ChannelEvent> history(UUID channelId, int limit);

    List<ChannelRef> listChannels(String tenancyId);

    CommitmentState commitmentState(UUID channelId, String commitmentId);
}
