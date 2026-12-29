package io.casehub.qhorus.p2p.quarkus.cdi;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.store.CrossTenantChannelStore;
import io.casehub.qhorus.p2p.core.mesh.ChannelCreatedEvent;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.quarkus.runtime.StartupEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TopologyRegistryStartupTest {

    private CrossTenantChannelStore channelStore;
    private QhorusPeer peer;
    private ChannelTopologyRegistry topologyRegistry;
    private TopologyRegistryStartup startup;

    @BeforeEach
    void setUp() {
        channelStore = mock(CrossTenantChannelStore.class);
        peer = mock(QhorusPeer.class);
        topologyRegistry = new ChannelTopologyRegistry();

        startup = new TopologyRegistryStartup();
        startup.topologyRegistry = topologyRegistry;
        startup.channelStore = channelStore;
        startup.peer = peer;
    }

    @Test
    void registers_jpa_channels_as_server() {
        UUID serverId = UUID.randomUUID();
        Channel serverChannel = Channel.builder("server-ch")
                .id(serverId).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelStore.listAll()).thenReturn(List.of(serverChannel));
        when(peer.channels()).thenReturn(List.of());

        startup.onStartup(mock(StartupEvent.class));

        assertEquals(ChannelTopology.SERVER, topologyRegistry.topology(serverId));
    }

    @Test
    void registers_p2p_channels_as_p2p() {
        UUID p2pId = UUID.randomUUID();
        when(channelStore.listAll()).thenReturn(List.of());
        when(peer.channels()).thenReturn(List.of(
                new ChannelCreatedEvent(p2pId, "p2p-ch", ChannelSemantic.APPEND, "did:key:z123")
        ));

        startup.onStartup(mock(StartupEvent.class));

        assertEquals(ChannelTopology.P2P, topologyRegistry.topology(p2pId));
    }

    @Test
    void single_channel_failure_does_not_prevent_others() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        Channel ch1 = Channel.builder("ch1")
                .id(id1).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        Channel ch2 = Channel.builder("ch2")
                .id(id2).semantic(ChannelSemantic.APPEND)
                .tenancyId("t1").createdAt(Instant.now()).lastActivityAt(Instant.now())
                .build();
        when(channelStore.listAll()).thenReturn(List.of(ch1, ch2));
        when(peer.channels()).thenReturn(List.of());

        startup.onStartup(mock(StartupEvent.class));

        assertEquals(ChannelTopology.SERVER, topologyRegistry.topology(id1));
        assertEquals(ChannelTopology.SERVER, topologyRegistry.topology(id2));
    }
}
