package io.casehub.qhorus.api.dispatch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChannelOptionsTest {

    @Test
    void defaults_returns_null_allowed_writers_and_empty_metadata() {
        var opts = ChannelOptions.defaults();
        assertNull(opts.allowedWriters());
        assertTrue(opts.metadata().isEmpty());
    }

    @Test
    void topology_enum_has_server_and_p2p() {
        assertEquals(2, ChannelTopology.values().length);
        assertNotNull(ChannelTopology.SERVER);
        assertNotNull(ChannelTopology.P2P);
    }

    @Test
    void channel_event_components_are_accessible() {
        var event = new ChannelEvent(
            java.util.UUID.randomUUID(), "test-channel", "agent-a",
            io.casehub.qhorus.api.message.MessageType.COMMAND,
            "do something", "corr-1", "agent-b",
            java.util.Map.of("key", "val"), java.time.Instant.now()
        );
        assertNotNull(event.channelId());
        assertEquals("test-channel", event.channelName());
        assertEquals("agent-a", event.sender());
        assertEquals("do something", event.content());
        assertEquals("corr-1", event.correlationId());
        assertEquals("agent-b", event.target());
        assertEquals("val", event.metadata().get("key"));
    }
}
