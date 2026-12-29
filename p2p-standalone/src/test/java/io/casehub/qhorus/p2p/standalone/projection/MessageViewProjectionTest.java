package io.casehub.qhorus.p2p.standalone.projection;

import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.message.MessageView;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MessageViewProjectionTest {

    private Ed25519Identity identity;
    private PeerIdentity agent;
    private EventLog log;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        agent = identity.generate();
        log = new EventLog(identity);
    }

    @Test
    void command_entry_projects_to_messageView_with_correct_sender_and_type() {
        var payload = new MessagePayload("role:review", "corr-1", "review this", Map.of());
        appendMessage(1L, "COMMAND", payload.toJson());

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertEquals(1, views.size());
        assertEquals(MessageType.COMMAND, views.get(0).type());
        assertEquals(agent.did(), views.get(0).sender());
        assertEquals("review this", views.get(0).content());
        assertEquals("corr-1", views.get(0).correlationId());
        assertEquals("role:review", views.get(0).target());
    }

    @Test
    void commitment_domain_entry_is_skipped() {
        appendEntry(1L, EventDomain.COMMITMENT, "STATE_CHANGE", "commit-1|OPEN");

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertTrue(views.isEmpty());
    }

    @Test
    void metadata_domain_entry_is_skipped() {
        appendEntry(1L, EventDomain.METADATA, "CHANNEL_CREATED", "test|APPEND");

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertTrue(views.isEmpty());
    }

    @Test
    void createdAt_derived_from_hlc_physical_component() {
        var payload = new MessagePayload("t", "c", "content", Map.of());
        appendMessageWithTimestamp(1L, "COMMAND", payload.toJson(), 1703865600000L);

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertEquals(1703865600000L, views.get(0).createdAt().toEpochMilli());
    }

    @Test
    void jpa_specific_fields_default_to_null_or_zero() {
        var payload = new MessagePayload("t", "c", "content", Map.of());
        appendMessage(1L, "COMMAND", payload.toJson());

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertNull(views.get(0).inReplyTo());
        assertNull(views.get(0).actorType());
        assertNull(views.get(0).deadline());
        assertEquals(0, views.get(0).replyCount());
        assertFalse(views.get(0).retraction());
    }

    @Test
    void malformed_json_payload_is_handled_gracefully() {
        appendMessage(1L, "COMMAND", "not-json");

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertEquals(1, views.size());
        assertEquals("not-json", views.get(0).content());
    }

    @Test
    void projection_over_empty_log_returns_empty_list() {
        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertTrue(views.isEmpty());
    }

    @Test
    void mixed_domains_returns_only_message_domain() {
        var payload = new MessagePayload("t", "c", "msg", Map.of());
        appendMessage(1L, "COMMAND", payload.toJson());
        appendEntry(2L, EventDomain.COMMITMENT, "STATE_CHANGE", "c1|OPEN");
        appendMessage(3L, "RESPONSE", new MessagePayload("t", "c", "reply", Map.of()).toJson());

        List<MessageView> views = log.project(new MessageViewProjection("ch-1"));
        assertEquals(2, views.size());
    }

    private void appendMessage(long seq, String eventType, String payload) {
        appendMessageWithTimestamp(seq, eventType, payload, 1000L + seq);
    }

    private void appendMessageWithTimestamp(long seq, String eventType, String payload, long physicalMs) {
        appendEntry(seq, EventDomain.MESSAGE, eventType, payload, physicalMs);
    }

    private void appendEntry(long seq, EventDomain domain, String eventType, String payload) {
        appendEntry(seq, domain, eventType, payload, 1000L + seq);
    }

    private void appendEntry(long seq, EventDomain domain, String eventType, String payload, long physicalMs) {
        MerkleHash prevHash = lastHash();
        var entry = EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(), HybridLogicalClock.of(physicalMs, 0),
                domain, eventType, payload,
                agent.keyPair().getPrivate());
        log.append(entry);
    }

    private MerkleHash lastHash() {
        var chain = log.entriesForAgent(agent.did());
        return chain.isEmpty() ? MerkleHash.genesis() : chain.get(chain.size() - 1).hash();
    }
}
