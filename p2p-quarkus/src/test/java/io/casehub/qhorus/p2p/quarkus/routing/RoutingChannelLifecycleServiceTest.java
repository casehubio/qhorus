package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.p2p.quarkus.impl.P2PChannelLifecycleService;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.runtime.dispatch.ServerChannelLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoutingChannelLifecycleServiceTest {

    private ServerChannelLifecycleService serverLifecycle;
    private P2PChannelLifecycleService p2pLifecycle;
    private ChannelTopologyRegistry topologyRegistry;
    private RoutingChannelLifecycleService service;

    @BeforeEach
    void setUp() {
        serverLifecycle = mock(ServerChannelLifecycleService.class);
        p2pLifecycle = mock(P2PChannelLifecycleService.class);
        topologyRegistry = new ChannelTopologyRegistry();
        service = new RoutingChannelLifecycleService(serverLifecycle, p2pLifecycle, topologyRegistry);
    }

    @Test
    void create_with_server_topology_delegates_to_server() {
        UUID channelId = UUID.randomUUID();
        when(serverLifecycle.findOrCreate(eq("ch"), eq(ChannelSemantic.APPEND),
                eq(ChannelTopology.SERVER), any())).thenReturn(new ChannelRef(channelId, "ch"));

        ChannelRef ref = service.findOrCreate("ch", ChannelSemantic.APPEND,
                ChannelTopology.SERVER, ChannelOptions.defaults());

        assertEquals(channelId, ref.id());
        verify(serverLifecycle).findOrCreate("ch", ChannelSemantic.APPEND,
                ChannelTopology.SERVER, ChannelOptions.defaults());
        verifyNoInteractions(p2pLifecycle);
    }

    @Test
    void create_with_p2p_topology_delegates_to_p2p() {
        UUID channelId = UUID.randomUUID();
        when(p2pLifecycle.findOrCreate(eq("p2p-ch"), eq(ChannelSemantic.APPEND),
                eq(ChannelTopology.P2P), any())).thenReturn(new ChannelRef(channelId, "p2p-ch"));

        ChannelRef ref = service.findOrCreate("p2p-ch", ChannelSemantic.APPEND,
                ChannelTopology.P2P, ChannelOptions.defaults());

        assertEquals(channelId, ref.id());
        verify(p2pLifecycle).findOrCreate("p2p-ch", ChannelSemantic.APPEND,
                ChannelTopology.P2P, ChannelOptions.defaults());
        verifyNoInteractions(serverLifecycle);
    }

    @Test
    void create_registers_in_topology_registry() {
        UUID channelId = UUID.randomUUID();
        when(serverLifecycle.findOrCreate(any(), any(), any(), any()))
                .thenReturn(new ChannelRef(channelId, "ch"));

        service.findOrCreate("ch", ChannelSemantic.APPEND,
                ChannelTopology.SERVER, ChannelOptions.defaults());

        assertEquals(ChannelTopology.SERVER, topologyRegistry.topology(channelId));
    }

    @Test
    void join_routes_based_on_registry() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "my-ch", ChannelTopology.P2P);
        when(p2pLifecycle.join("my-ch")).thenReturn(new ChannelRef(channelId, "my-ch"));

        service.join("my-ch");
        verify(p2pLifecycle).join("my-ch");
    }

    @Test
    void leave_routes_by_topology() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", ChannelTopology.SERVER);

        service.leave(channelId);
        verify(serverLifecycle).leave(channelId);
    }
}
