package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.trust.TrustTier;

import java.util.List;
import java.util.Set;

public record P2PChannelMetadata(
        String name,
        ChannelSemantic semantic,
        List<String> allowedWriters,
        Set<MessageType> allowedTypes,
        Set<MessageType> deniedTypes,
        List<String> protocols,
        TrustTier trustFloor) {

    public P2PChannelMetadata {
        allowedWriters = allowedWriters == null ? List.of() : List.copyOf(allowedWriters);
        allowedTypes   = allowedTypes == null ? Set.of() : Set.copyOf(allowedTypes);
        deniedTypes    = deniedTypes == null ? Set.of() : Set.copyOf(deniedTypes);
        protocols      = protocols == null ? List.of() : List.copyOf(protocols);
    }

    public static P2PChannelMetadata simple(String name, ChannelSemantic semantic) {
        return new P2PChannelMetadata(name, semantic, List.of(), Set.of(), Set.of(), List.of(), null);
    }
}
