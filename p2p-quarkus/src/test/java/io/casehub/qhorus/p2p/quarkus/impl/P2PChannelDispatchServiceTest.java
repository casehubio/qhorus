package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.*;

class P2PChannelDispatchServiceTest {

    private QhorusPeer peer;
    private ChannelTopologyRegistry topologyRegistry;
    private P2PChannelDispatchService service;

    @BeforeEach
    void setUp() {
        peer = mock(QhorusPeer.class);
        topologyRegistry = new ChannelTopologyRegistry();
        service = new P2PChannelDispatchService(peer, topologyRegistry);
    }

    @Test
    void dispatch_command_delegates_to_sendCommand() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", io.casehub.qhorus.api.dispatch.ChannelTopology.P2P);
        P2PChannel channel = mock(P2PChannel.class);
        when(peer.join("ch")).thenReturn(channel);

        service.dispatch(channelId, MessageType.COMMAND, "do it",
                "agent-a", "agent-b", null, Map.of());

        verify(channel).sendCommand("agent-b", "do it");
    }

    @Test
    void dispatch_query_delegates_to_sendQuery() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", io.casehub.qhorus.api.dispatch.ChannelTopology.P2P);
        P2PChannel channel = mock(P2PChannel.class);
        when(peer.join("ch")).thenReturn(channel);

        service.dispatch(channelId, MessageType.QUERY, "ask something",
                "agent-a", "agent-b", null, Map.of());

        verify(channel).sendQuery("agent-b", "ask something");
    }

    @Test
    void dispatch_response_delegates_to_respond() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", io.casehub.qhorus.api.dispatch.ChannelTopology.P2P);
        P2PChannel channel = mock(P2PChannel.class);
        when(peer.join("ch")).thenReturn(channel);

        service.dispatch(channelId, MessageType.RESPONSE, "answer",
                "agent-b", null, "corr-1", Map.of());

        verify(channel).respond("corr-1", "answer");
    }

    @Test
    void dispatch_status_delegates_to_sendStatus() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", io.casehub.qhorus.api.dispatch.ChannelTopology.P2P);
        P2PChannel channel = mock(P2PChannel.class);
        when(peer.join("ch")).thenReturn(channel);

        service.dispatch(channelId, MessageType.STATUS, "working",
                "agent-b", null, "corr-1", Map.of());

        verify(channel).sendStatus("corr-1", "working");
    }

    @Test
    void dispatch_decline_delegates_to_decline() {
        UUID channelId = UUID.randomUUID();
        topologyRegistry.register(channelId, "ch", io.casehub.qhorus.api.dispatch.ChannelTopology.P2P);
        P2PChannel channel = mock(P2PChannel.class);
        when(peer.join("ch")).thenReturn(channel);

        service.dispatch(channelId, MessageType.DECLINE, "cannot do",
                "agent-b", null, "corr-1", Map.of());

        verify(channel).decline("corr-1", "cannot do");
    }
}
