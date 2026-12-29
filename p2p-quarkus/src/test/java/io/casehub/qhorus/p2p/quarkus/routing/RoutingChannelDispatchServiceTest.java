package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.UnknownChannelException;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.quarkus.impl.P2PChannelDispatchService;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.runtime.dispatch.ServerChannelDispatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoutingChannelDispatchServiceTest {

    private ServerChannelDispatchService serverDispatch;
    private P2PChannelDispatchService p2pDispatch;
    private ChannelTopologyRegistry topologyRegistry;
    private RoutingChannelDispatchService service;

    @BeforeEach
    void setUp() {
        serverDispatch = mock(ServerChannelDispatchService.class);
        p2pDispatch = mock(P2PChannelDispatchService.class);
        topologyRegistry = new ChannelTopologyRegistry();
        service = new RoutingChannelDispatchService(serverDispatch, p2pDispatch, topologyRegistry);
    }

    @Test
    void dispatch_to_server_channel_delegates_to_server() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "server-ch", ChannelTopology.SERVER);

        service.dispatch(channelId, MessageType.COMMAND, "review PR",
                "agent-a", "agent-b", "corr-1", Map.of("key", "val"));

        verify(serverDispatch).dispatch(channelId, MessageType.COMMAND, "review PR",
                "agent-a", "agent-b", "corr-1", Map.of("key", "val"));
        verifyNoInteractions(p2pDispatch);
    }

    @Test
    void dispatch_to_p2p_channel_delegates_to_p2p() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "p2p-ch", ChannelTopology.P2P);

        service.dispatch(channelId, MessageType.COMMAND, "do it",
                "agent-a", "agent-b", null, Map.of());

        verify(p2pDispatch).dispatch(channelId, MessageType.COMMAND, "do it",
                "agent-a", "agent-b", null, Map.of());
        verifyNoInteractions(serverDispatch);
    }

    @Test
    void dispatch_to_unknown_channel_throws() {
        assertThrows(UnknownChannelException.class, () ->
                service.dispatch(UUID.randomUUID(), MessageType.COMMAND, "x",
                        "a", "b", null, Map.of()));
    }
}
