package io.casehub.qhorus.p2p.standalone.message;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MessagePayloadTest {

    @Test
    void toJson_produces_canonical_json_with_sorted_keys() {
        var payload = new MessagePayload("role:code-review", "corr-1", "review this", Map.of());
        String json = payload.toJson();
        assertTrue(json.startsWith("{\"content\":"), "JCS sorts keys alphabetically, got: " + json);
        assertTrue(json.contains("\"correlationId\":\"corr-1\""));
        assertTrue(json.contains("\"target\":\"role:code-review\""));
    }

    @Test
    void fromJson_roundtrip_preserves_all_fields() {
        var original = new MessagePayload("did:key:z6Mk...", "uuid-123", "hello", Map.of("key", "value"));
        String json = original.toJson();
        var restored = MessagePayload.fromJson(json);
        assertEquals(original.target(), restored.target());
        assertEquals(original.correlationId(), restored.correlationId());
        assertEquals(original.content(), restored.content());
        assertEquals(original.headers(), restored.headers());
    }

    @Test
    void null_target_serializes_with_null_in_json() {
        var payload = new MessagePayload(null, "corr-1", "content", Map.of());
        String json = payload.toJson();
        assertTrue(json.contains("\"target\":null"));
        var restored = MessagePayload.fromJson(json);
        assertNull(restored.target());
    }

    @Test
    void null_headers_defaults_to_empty_map() {
        var payload = new MessagePayload("target", "corr", "content", null);
        assertEquals(Map.of(), payload.headers());
    }

    @Test
    void special_characters_roundtrip_correctly() {
        var payload = new MessagePayload("target", "corr", "hello \"world\" \n\t\u00e9", Map.of());
        String json = payload.toJson();
        var restored = MessagePayload.fromJson(json);
        assertEquals(payload.content(), restored.content());
    }

    @Test
    void fromJson_with_malformed_json_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> MessagePayload.fromJson("not-json{{{"));
    }

    @Test
    void fromJson_with_missing_fields_handles_gracefully() {
        var restored = MessagePayload.fromJson("{\"content\":\"hello\"}");
        assertEquals("hello", restored.content());
        assertNull(restored.target());
        assertNull(restored.correlationId());
        assertEquals(Map.of(), restored.headers());
    }

    @Test
    void fromJson_with_extra_unknown_fields_is_tolerant() {
        var restored = MessagePayload.fromJson("{\"content\":\"hello\",\"unknown\":\"field\",\"target\":\"t\"}");
        assertEquals("hello", restored.content());
        assertEquals("t", restored.target());
    }

    @Property
    void json_roundtrip_preserves_content(@ForAll String content) {
        var payload = new MessagePayload("target", "corr", content, Map.of());
        String json = payload.toJson();
        var restored = MessagePayload.fromJson(json);
        assertEquals(content, restored.content());
    }
}
