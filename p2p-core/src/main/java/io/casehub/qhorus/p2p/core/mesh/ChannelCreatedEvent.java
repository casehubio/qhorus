package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.api.channel.ChannelSemantic;

public record ChannelCreatedEvent(String channelName, ChannelSemantic semantic, String creatorDid) {
}
