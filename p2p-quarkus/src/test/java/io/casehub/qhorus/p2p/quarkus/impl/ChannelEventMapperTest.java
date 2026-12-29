package io.casehub.qhorus.p2p.quarkus.impl;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChannelEventMapperTest {

    @Test
    void maps_message_entry_to_channel_event() {
        UUID channelId = UUID.randomUUID();
        var identity = new Ed25519Identity().generate();
        MessagePayload payload = new MessagePayload("agent-b", "corr-1", "do it", Map.of("key", "val"));

        EventLogEntry entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(identity.did(), 1L)),
                identity.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload.toJson(),
                identity.keyPair().getPrivate()
        );

        ChannelEvent event = ChannelEventMapper.fromEntry(channelId, "test-ch", entry);

        assertNotNull(event);
        assertEquals(channelId, event.channelId());
        assertEquals("test-ch", event.channelName());
        assertEquals(identity.did(), event.sender());
        assertEquals(MessageType.COMMAND, event.type());
        assertEquals("do it", event.content());
        assertEquals("corr-1", event.correlationId());
        assertEquals("agent-b", event.target());
        assertEquals("val", event.metadata().get("key"));
    }

    @Test
    void skips_non_message_domain() {
        var identity = new Ed25519Identity().generate();
        EventLogEntry entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(identity.did(), 1L)),
                identity.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.METADATA,
                "CHANNEL_CREATED",
                "some|APPEND",
                identity.keyPair().getPrivate()
        );

        assertNull(ChannelEventMapper.fromEntry(UUID.randomUUID(), "ch", entry));
    }

    @Test
    void handles_null_target_in_payload() {
        UUID channelId = UUID.randomUUID();
        var identity = new Ed25519Identity().generate();
        MessagePayload payload = new MessagePayload(null, "corr-1", "status update", Map.of());

        EventLogEntry entry = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(identity.did(), 1L)),
                identity.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "STATUS",
                payload.toJson(),
                identity.keyPair().getPrivate()
        );

        ChannelEvent event = ChannelEventMapper.fromEntry(channelId, "ch", entry);
        assertNotNull(event);
        assertNull(event.target());
        assertEquals("status update", event.content());
    }
}
