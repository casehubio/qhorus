package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.*;
import io.casehub.qhorus.api.store.CrossTenantChannelStore;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.message.CommitmentService;
import io.casehub.qhorus.runtime.message.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServerChannelQueryServiceTest {

    private ChannelService channelService;
    private CrossTenantChannelStore channelStore;
    private MessageService messageService;
    private CommitmentService commitmentService;
    private ServerChannelQueryService service;

    @BeforeEach
    void setUp() {
        channelService = mock(ChannelService.class);
        channelStore = mock(CrossTenantChannelStore.class);
        messageService = mock(MessageService.class);
        commitmentService = mock(CommitmentService.class);
        service = new ServerChannelQueryService(channelService, channelStore, messageService, commitmentService);
    }

    @Test
    void resolve_by_uuid_delegates_to_store() {
        UUID id = UUID.randomUUID();
        Channel channel = Channel.builder("ch")
                .id(id).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelStore.findById(id)).thenReturn(Optional.of(channel));

        Optional<ChannelRef> ref = service.resolve(id.toString());
        assertTrue(ref.isPresent());
        assertEquals(id, ref.get().id());
    }

    @Test
    void resolve_by_name_delegates_to_channel_service() {
        UUID id = UUID.randomUUID();
        Channel channel = Channel.builder("my-channel")
                .id(id).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelService.findByName("my-channel")).thenReturn(Optional.of(channel));

        Optional<ChannelRef> ref = service.resolve("my-channel");
        assertTrue(ref.isPresent());
        assertEquals("my-channel", ref.get().name());
    }

    @Test
    void topology_always_returns_server() {
        assertEquals(ChannelTopology.SERVER, service.topology(UUID.randomUUID()));
    }

    @Test
    void history_maps_messages_to_channel_events() {
        UUID channelId = UUID.randomUUID();
        Message msg = Message.builder()
                .id(1L).channelId(channelId).sender("agent-a")
                .messageType(MessageType.COMMAND).content("do it")
                .correlationId("corr-1").target("agent-b")
                .createdAt(Instant.now())
                .build();
        when(messageService.history(channelId, 0L, 10)).thenReturn(List.of(msg));

        List<ChannelEvent> events = service.history(channelId, 10);
        assertEquals(1, events.size());
        assertEquals("agent-a", events.get(0).sender());
        assertEquals(MessageType.COMMAND, events.get(0).type());
        assertEquals("do it", events.get(0).content());
    }

    @Test
    void listChannels_returns_refs_from_store() {
        Channel ch1 = Channel.builder("ch1")
                .id(UUID.randomUUID()).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        Channel ch2 = Channel.builder("ch2")
                .id(UUID.randomUUID()).semantic(ChannelSemantic.COLLECT)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelStore.listAll()).thenReturn(List.of(ch1, ch2));

        List<ChannelRef> refs = service.listChannels("t1");
        assertEquals(2, refs.size());
    }

    @Test
    void commitmentState_delegates_to_commitment_service() {
        UUID channelId = UUID.randomUUID();
        Commitment commitment = Commitment.builder()
                .id(UUID.randomUUID()).correlationId("corr-1")
                .channelId(channelId).messageType(MessageType.COMMAND)
                .requester("agent-a").obligor("agent-b")
                .state(CommitmentState.OPEN).createdAt(Instant.now())
                .build();
        when(commitmentService.findByCorrelationId("corr-1")).thenReturn(Optional.of(commitment));

        CommitmentState state = service.commitmentState(channelId, "corr-1");
        assertEquals(CommitmentState.OPEN, state);
    }
}
