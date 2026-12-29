package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.channel.FindOrCreateResult;
import io.casehub.qhorus.api.dispatch.ChannelLifecycleService;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.dispatch.UnknownChannelException;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.gateway.ChannelGateway;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.UUID;

@ApplicationScoped
@DefaultBean
@ServerMode
public class ServerChannelLifecycleService implements ChannelLifecycleService {

    private final ChannelService channelService;
    private final ChannelGateway channelGateway;

    @Inject
    public ServerChannelLifecycleService(ChannelService channelService, ChannelGateway channelGateway) {
        this.channelService = channelService;
        this.channelGateway = channelGateway;
    }

    @Override
    public ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                                   ChannelTopology topology, ChannelOptions options) {
        var builder = ChannelCreateRequest.builder(name).semantic(semantic);
        if (options != null) {
            if (options.allowedWriters() != null) {
                builder.allowedWriters(options.allowedWriters());
            }
            if (options.metadata() != null) {
                builder.metadata(options.metadata());
            }
        }

        FindOrCreateResult result = channelService.findOrCreate(builder.build());
        var ref = new ChannelRef(result.channel().id(), result.channel().name());

        if (result.wasCreated()) {
            channelGateway.initChannel(result.channel().id(), ref);
        }

        return ref;
    }

    @Override
    public ChannelRef join(String name) {
        var channel = channelService.findByName(name)
                .orElseThrow(() -> new IllegalArgumentException("Channel not found: " + name));
        return new ChannelRef(channel.id(), channel.name());
    }

    @Override
    public void leave(UUID channelId) {
        // No-op for server channels (spec §5)
    }

    @Override
    public void close(UUID channelId) {
        var channel = channelService.findById(channelId)
                .orElseThrow(() -> new UnknownChannelException(channelId));
        channelGateway.closeChannel(channelId, new ChannelRef(channel.id(), channel.name()));
    }
}
