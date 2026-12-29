package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.channel.FindOrCreateResult;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.gateway.ChannelGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ServerChannelLifecycleServiceTest {

    private ChannelService channelService;
    private ChannelGateway channelGateway;
    private ServerChannelLifecycleService service;

    @BeforeEach
    void setUp() {
        channelService = mock(ChannelService.class);
        channelGateway = mock(ChannelGateway.class);
        service = new ServerChannelLifecycleService(channelService, channelGateway);
    }

    @Test
    void findOrCreate_delegates_to_channel_service_and_returns_ref() {
        UUID channelId = UUID.randomUUID();
        Channel channel = Channel.builder("test-channel")
                .id(channelId).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelService.findOrCreate(any())).thenReturn(new FindOrCreateResult(channel, true));

        ChannelRef ref = service.findOrCreate("test-channel", ChannelSemantic.APPEND,
                ChannelTopology.SERVER, ChannelOptions.defaults());

        assertEquals(channelId, ref.id());
        assertEquals("test-channel", ref.name());
    }

    @Test
    void findOrCreate_calls_gateway_initChannel_on_new_creation() {
        UUID channelId = UUID.randomUUID();
        Channel channel = Channel.builder("new-ch")
                .id(channelId).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelService.findOrCreate(any())).thenReturn(new FindOrCreateResult(channel, true));

        service.findOrCreate("new-ch", ChannelSemantic.APPEND,
                ChannelTopology.SERVER, ChannelOptions.defaults());

        verify(channelGateway).initChannel(eq(channelId), any(ChannelRef.class));
    }

    @Test
    void join_returns_channel_ref_from_lookup() {
        UUID channelId = UUID.randomUUID();
        Channel channel = Channel.builder("existing")
                .id(channelId).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelService.findByName("existing")).thenReturn(Optional.of(channel));

        ChannelRef ref = service.join("existing");
        assertEquals(channelId, ref.id());
        assertEquals("existing", ref.name());
    }

    @Test
    void leave_is_no_op() {
        service.leave(UUID.randomUUID());
        verifyNoInteractions(channelService, channelGateway);
    }

    @Test
    void close_delegates_to_gateway() {
        UUID channelId = UUID.randomUUID();
        Channel channel = Channel.builder("ch")
                .id(channelId).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelService.findById(channelId)).thenReturn(Optional.of(channel));

        service.close(channelId);
        verify(channelGateway).closeChannel(eq(channelId), any(ChannelRef.class));
    }
}
