package io.casehub.qhorus.p2p.standalone.message;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.qhorus.signing.core.JcsCanonicalizer;

import java.nio.charset.StandardCharsets;
import java.util.Map;

public record MessagePayload(String target, String correlationId, String content, Map<String, String> headers) {

    public MessagePayload {
        if (headers == null) {
            headers = Map.of();
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String toJson() {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("content", content);
        node.put("correlationId", correlationId);
        ObjectNode headersNode = MAPPER.createObjectNode();
        if (headers != null) {
            headers.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(e -> headersNode.put(e.getKey(), e.getValue()));
        }
        node.set("headers", headersNode);
        node.put("target", target);
        return new String(JcsCanonicalizer.canonicalize(node), StandardCharsets.UTF_8);
    }

    public static MessagePayload fromJson(String json) {
        try {
            var tree = MAPPER.readTree(json);
            String target = tree.has("target") && !tree.get("target").isNull() ? tree.get("target").asText() : null;
            String correlationId = tree.has("correlationId") && !tree.get("correlationId").isNull() ? tree.get("correlationId").asText() : null;
            String content = tree.has("content") && !tree.get("content").isNull() ? tree.get("content").asText() : null;
            Map<String, String> headers = Map.of();
            if (tree.has("headers") && tree.get("headers").isObject()) {
                var headersNode = tree.get("headers");
                var builder = new java.util.HashMap<String, String>();
                headersNode.fields().forEachRemaining(e -> builder.put(e.getKey(), e.getValue().asText()));
                headers = Map.copyOf(builder);
            }
            return new MessagePayload(target, correlationId, content, headers);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse MessagePayload JSON: " + json, e);
        }
    }
}
