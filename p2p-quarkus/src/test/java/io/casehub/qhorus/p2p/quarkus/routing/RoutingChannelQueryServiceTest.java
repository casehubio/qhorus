package io.casehub.qhorus.p2p.quarkus.routing;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.quarkus.impl.P2PChannelQueryService;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.runtime.dispatch.ServerChannelQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoutingChannelQueryServiceTest {

    private ServerChannelQueryService serverQuery;
    private P2PChannelQueryService p2pQuery;
    private ChannelTopologyRegistry topologyRegistry;
    private RoutingChannelQueryService service;

    @BeforeEach
    void setUp() {
        serverQuery = mock(ServerChannelQueryService.class);
        p2pQuery = mock(P2PChannelQueryService.class);
        topologyRegistry = new ChannelTopologyRegistry();
        service = new RoutingChannelQueryService(serverQuery, p2pQuery, topologyRegistry);
    }

    @Test
    void resolve_checks_server_then_p2p() {
        UUID id = UUID.randomUUID();
        when(serverQuery.resolve("my-ch")).thenReturn(Optional.of(new ChannelRef(id, "my-ch")));

        Optional<ChannelRef> ref = service.resolve("my-ch");
        assertTrue(ref.isPresent());
        assertEquals(id, ref.get().id());
    }

    @Test
    void resolve_falls_back_to_p2p_when_server_empty() {
        UUID id = UUID.randomUUID();
        when(serverQuery.resolve("p2p-ch")).thenReturn(Optional.empty());
        when(p2pQuery.resolve("p2p-ch")).thenReturn(Optional.of(new ChannelRef(id, "p2p-ch")));

        Optional<ChannelRef> ref = service.resolve("p2p-ch");
        assertTrue(ref.isPresent());
        assertEquals(id, ref.get().id());
    }

    @Test
    void topology_delegates_to_registry() {
        UUID id = UUID.randomUUID();
        topologyRegistry.register(id, "ch", ChannelTopology.P2P);
        assertEquals(ChannelTopology.P2P, service.topology(id));
    }

    @Test
    void listChannels_merges_both_topologies() {
        UUID serverId = UUID.randomUUID();
        UUID p2pId = UUID.randomUUID();
        when(serverQuery.listChannels("t1")).thenReturn(List.of(new ChannelRef(serverId, "server-ch")));
        when(p2pQuery.listChannels("t1")).thenReturn(List.of(new ChannelRef(p2pId, "p2p-ch")));

        List<ChannelRef> refs = service.listChannels("t1");
        assertEquals(2, refs.size());
    }

    @Test
    void history_routes_by_topology() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "p2p-ch", ChannelTopology.P2P);
        ChannelEvent event = new ChannelEvent(channelId, "p2p-ch", "agent", MessageType.COMMAND,
                "content", null, null, Map.of(), Instant.now());
        when(p2pQuery.history(channelId, 10)).thenReturn(List.of(event));

        List<ChannelEvent> events = service.history(channelId, 10);
        assertEquals(1, events.size());
        verify(p2pQuery).history(channelId, 10);
        verifyNoInteractions(serverQuery);
    }
}
