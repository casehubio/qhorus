package io.casehub.qhorus.api.governance;

import java.util.Map;

public record StructuredDeclaration(
        String namespace,
        String templateName,
        Map<String, String> fields) {

    public StructuredDeclaration {
        if (templateName == null || templateName.isBlank())
            throw new IllegalArgumentException("templateName is required");
        fields = fields != null ? Map.copyOf(fields) : Map.of();
    }
}
