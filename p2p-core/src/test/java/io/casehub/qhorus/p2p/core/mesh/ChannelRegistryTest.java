package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChannelRegistryTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private PeerIdentity agentB;
    private EventLog controlLog;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        agentB = identityProvider.generate();
        controlLog = new EventLog(identityProvider);
    }

    @Test
    void channel_creation_publishes_to_control_log() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("test-channel", ChannelSemantic.APPEND, agentA);
        assertEquals(1, controlLog.size());
    }

    @Test
    void channel_discovery_from_registry_projection() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("work-channel", ChannelSemantic.APPEND, agentA);
        var found = registry.findByName("work-channel");
        assertTrue(found.isPresent());
        assertEquals("work-channel", found.get().channelName());
        assertEquals(ChannelSemantic.APPEND, found.get().semantic());
    }

    @Test
    void concurrent_create_same_name_same_semantic_is_idempotent() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("shared", ChannelSemantic.APPEND, agentA);
        registry.createChannel("shared", ChannelSemantic.APPEND, agentB);
        var found = registry.findByName("shared");
        assertTrue(found.isPresent());
        assertEquals(ChannelSemantic.APPEND, found.get().semantic());
    }

    @Test
    void concurrent_create_same_name_different_semantic_keeps_first() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("conflict", ChannelSemantic.APPEND, agentA);
        registry.createChannel("conflict", ChannelSemantic.LAST_WRITE, agentB);
        var found = registry.findByName("conflict");
        assertTrue(found.isPresent());
        assertEquals(ChannelSemantic.APPEND, found.get().semantic());
    }

    @Test
    void unknown_channel_returns_empty() {
        var registry = new ChannelRegistry(controlLog);
        var found = registry.findByName("nonexistent");
        assertTrue(found.isEmpty());
    }

    @Test
    void list_all_channels() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("alpha", ChannelSemantic.APPEND, agentA);
        registry.createChannel("beta", ChannelSemantic.COLLECT, agentB);
        var all = registry.allChannels();
        assertEquals(2, all.size());
    }

    @Test
    void channel_created_event_has_non_null_uuid() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("test-ch", ChannelSemantic.APPEND, agentA);
        var event = registry.findByName("test-ch").orElseThrow();
        assertNotNull(event.channelId());
    }

    @Test
    void find_by_id_returns_correct_channel() {
        var registry = new ChannelRegistry(controlLog);
        registry.createChannel("test-ch", ChannelSemantic.APPEND, agentA);
        var event = registry.findByName("test-ch").orElseThrow();
        var found = registry.findById(event.channelId());
        assertTrue(found.isPresent());
        assertEquals("test-ch", found.get().channelName());
    }


}
