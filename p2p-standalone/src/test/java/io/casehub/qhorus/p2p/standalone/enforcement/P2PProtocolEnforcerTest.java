package io.casehub.qhorus.p2p.standalone.enforcement;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.ChannelProtocol;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.ProtocolContext;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannelMetadata;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class P2PProtocolEnforcerTest {

    private Ed25519Identity identity;
    private EventLog log;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        log = new EventLog(identity);
    }

    @Test
    void enforcer_with_no_protocols_returns_empty_advisory_list() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = P2PChannelMetadata.simple("ch", ChannelSemantic.APPEND);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "sender", MessageType.COMMAND, payload, List::of);
        assertTrue(advisories.isEmpty());
    }

    @Test
    void enforcer_evaluates_registered_protocol_and_returns_advisories() {
        ChannelProtocol warningProtocol = new ChannelProtocol() {
            @Override public String protocolName() { return "test-warn"; }
            @Override public List<DispatchAdvisory> evaluate(ProtocolContext ctx) {
                return List.of(new DispatchAdvisory("test", Severity.WARNING, "just a warning", Map.of(), null));
            }
        };
        var enforcer = new P2PProtocolEnforcer(Map.of("test-warn", warningProtocol));
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of("test-warn"), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "sender", MessageType.COMMAND, payload, List::of);
        assertEquals(1, advisories.size());
        assertEquals(Severity.WARNING, advisories.get(0).severity());
        assertFalse(enforcer.hasBlockingAdvisory(advisories));
    }

    @Test
    void enforcer_with_critical_advisory_is_blocking() {
        ChannelProtocol blockingProtocol = new ChannelProtocol() {
            @Override public String protocolName() { return "test-block"; }
            @Override public List<DispatchAdvisory> evaluate(ProtocolContext ctx) {
                return List.of(new DispatchAdvisory("test", Severity.CRITICAL, "blocked", Map.of(), null));
            }
        };
        var enforcer = new P2PProtocolEnforcer(Map.of("test-block", blockingProtocol));
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of("test-block"), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "sender", MessageType.COMMAND, payload, List::of);
        assertTrue(enforcer.hasBlockingAdvisory(advisories));
    }

    @Test
    void allowed_writers_with_empty_list_permits_all() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = P2PChannelMetadata.simple("ch", ChannelSemantic.APPEND);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "any-sender", MessageType.COMMAND, payload, List::of);
        assertTrue(advisories.isEmpty());
    }

    @Test
    void allowed_writers_blocks_sender_not_in_list() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of("did:key:zAllowed"), Set.of(), Set.of(), List.of(), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "did:key:zNotAllowed", MessageType.COMMAND, payload, List::of);
        assertTrue(enforcer.hasBlockingAdvisory(advisories));
    }

    @Test
    void allowed_writers_with_role_matches_capability() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of("role:admin"), Set.of(), Set.of(), List.of(), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "did:key:zUser", MessageType.COMMAND, payload,
                () -> List.of("role:admin"));
        assertTrue(advisories.isEmpty());
    }

    @Test
    void denied_message_type_is_blocked() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(MessageType.EVENT), List.of(), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "sender", MessageType.EVENT, payload, List::of);
        assertTrue(enforcer.hasBlockingAdvisory(advisories));
    }

    @Test
    void unknown_protocol_name_is_logged_and_skipped() {
        var enforcer = new P2PProtocolEnforcer(Map.of());
        var metadata = new P2PChannelMetadata("ch", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of("nonexistent-protocol"), null);
        var payload = new MessagePayload("target", "corr", "content", Map.of());

        var advisories = enforcer.evaluate(metadata, log, "sender", MessageType.COMMAND, payload, List::of);
        assertTrue(advisories.isEmpty());
    }
}
