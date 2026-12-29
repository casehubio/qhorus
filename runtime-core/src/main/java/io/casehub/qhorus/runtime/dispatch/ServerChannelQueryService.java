package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelQueryService;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.Message;
import io.casehub.qhorus.api.store.CrossTenantChannelStore;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.message.CommitmentService;
import io.casehub.qhorus.runtime.message.MessageService;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@DefaultBean
@ServerMode
public class ServerChannelQueryService implements ChannelQueryService {

    private final ChannelService channelService;
    private final CrossTenantChannelStore channelStore;
    private final MessageService messageService;
    private final CommitmentService commitmentService;

    @Inject
    public ServerChannelQueryService(ChannelService channelService,
                                     CrossTenantChannelStore channelStore,
                                     MessageService messageService,
                                     CommitmentService commitmentService) {
        this.channelService = channelService;
        this.channelStore = channelStore;
        this.messageService = messageService;
        this.commitmentService = commitmentService;
    }

    @Override
    public Optional<ChannelRef> resolve(String channelNameOrId) {
        try {
            UUID id = UUID.fromString(channelNameOrId);
            return channelStore.findById(id)
                    .map(ch -> new ChannelRef(ch.id(), ch.name()));
        } catch (IllegalArgumentException e) {
            return channelService.findByName(channelNameOrId)
                    .map(ch -> new ChannelRef(ch.id(), ch.name()));
        }
    }

    @Override
    public ChannelTopology topology(UUID channelId) {
        return ChannelTopology.SERVER;
    }

    @Override
    public List<ChannelEvent> history(UUID channelId, int limit) {
        return messageService.history(channelId, 0L, limit).stream()
                .map(this::toChannelEvent)
                .toList();
    }

    @Override
    public List<ChannelRef> listChannels(String tenancyId) {
        return channelStore.listAll().stream()
                .filter(ch -> tenancyId == null || tenancyId.equals(ch.tenancyId()))
                .map(ch -> new ChannelRef(ch.id(), ch.name()))
                .toList();
    }

    @Override
    public CommitmentState commitmentState(UUID channelId, String commitmentId) {
        return commitmentService.findByCorrelationId(commitmentId)
                .map(c -> c.state())
                .orElse(null);
    }

    private ChannelEvent toChannelEvent(Message msg) {
        return new ChannelEvent(
                msg.channelId(),
                null,
                msg.sender(),
                msg.messageType(),
                msg.content(),
                msg.correlationId(),
                msg.target(),
                Map.of(),
                msg.createdAt()
        );
    }
}
