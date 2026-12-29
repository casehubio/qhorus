package io.casehub.qhorus.p2p.standalone.enforcement;

import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.message.MessageView;
import io.casehub.qhorus.api.spi.ChannelProtocol;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.ProtocolContext;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannelMetadata;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import io.casehub.qhorus.p2p.standalone.projection.EnhancedCommitmentProjection;
import io.casehub.qhorus.p2p.standalone.projection.MessageViewProjection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;

public class P2PProtocolEnforcer {

    private static final Logger LOG = Logger.getLogger(P2PProtocolEnforcer.class.getName());

    private final Map<String, ChannelProtocol> protocolRegistry;

    public P2PProtocolEnforcer(Map<String, ChannelProtocol> protocolRegistry) {
        this.protocolRegistry = Map.copyOf(protocolRegistry);
    }

    public List<DispatchAdvisory> evaluate(
            P2PChannelMetadata metadata,
            EventLog channelLog,
            String sender,
            MessageType incomingType,
            MessagePayload payload,
            Supplier<List<String>> senderCapabilities) {

        var advisories = new ArrayList<DispatchAdvisory>();

        if (!isAllowedWriter(sender, metadata.allowedWriters(), senderCapabilities)) {
            advisories.add(new DispatchAdvisory(
                    "AllowedWritersPolicy", Severity.CRITICAL,
                    "Sender " + sender + " is not in the allowed writers list",
                    Map.of(), null));
        }

        if (!metadata.deniedTypes().isEmpty() && metadata.deniedTypes().contains(incomingType)) {
            advisories.add(new DispatchAdvisory(
                    "MessageTypePolicy", Severity.CRITICAL,
                    "Message type " + incomingType + " is denied on this channel",
                    Map.of(), null));
        }

        if (!metadata.allowedTypes().isEmpty() && !metadata.allowedTypes().contains(incomingType)) {
            advisories.add(new DispatchAdvisory(
                    "MessageTypePolicy", Severity.CRITICAL,
                    "Message type " + incomingType + " is not in the allowed types list",
                    Map.of(), null));
        }

        List<MessageView> recentMessages = channelLog.project(new MessageViewProjection(metadata.name()));
        Map<String, Commitment> commitmentMap = channelLog.project(new EnhancedCommitmentProjection(metadata.name()));
        List<Commitment> activeCommitments = commitmentMap.values().stream()
                .filter(c -> !c.state().isTerminal())
                .toList();

        UUID channelUuid = UUID.nameUUIDFromBytes(metadata.name().getBytes());
        ProtocolContext context = new ProtocolContext(
                channelUuid,
                metadata.name(),
                incomingType,
                sender,
                payload != null ? payload.correlationId() : null,
                payload != null ? payload.content() : null,
                List.of(),
                recentMessages,
                activeCommitments,
                Map.of()
        );

        for (String protocolName : metadata.protocols()) {
            ChannelProtocol protocol = protocolRegistry.get(protocolName);
            if (protocol == null) {
                LOG.warning("Unknown protocol '" + protocolName + "' registered on channel '" + metadata.name() + "' — skipped");
                continue;
            }
            advisories.addAll(protocol.evaluate(context));
        }

        return List.copyOf(advisories);
    }

    public boolean hasBlockingAdvisory(List<DispatchAdvisory> advisories) {
        return advisories.stream().anyMatch(a -> a.severity() == Severity.CRITICAL);
    }

    private static boolean isAllowedWriter(String sender, List<String> allowedWriters, Supplier<List<String>> senderTags) {
        if (allowedWriters == null || allowedWriters.isEmpty()) return true;
        List<String> tags = null;
        for (String entry : allowedWriters) {
            if (entry == null || entry.isEmpty()) continue;
            if (entry.startsWith("capability:") || entry.startsWith("role:")) {
                if (tags == null) tags = senderTags.get();
                if (tags.contains(entry)) return true;
            } else {
                if (entry.equals(sender)) return true;
            }
        }
        return false;
    }
}
