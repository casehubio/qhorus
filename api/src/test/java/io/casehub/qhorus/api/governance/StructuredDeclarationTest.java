package io.casehub.qhorus.api.governance;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StructuredDeclarationTest {

    @Test
    void construction_withAllFields() {
        var decl = new StructuredDeclaration("governance:task", "assignment",
                Map.of("task", "bug-123", "assignee", "agent-alpha"));
        assertThat(decl.namespace()).isEqualTo("governance:task");
        assertThat(decl.templateName()).isEqualTo("assignment");
        assertThat(decl.fields()).containsEntry("task", "bug-123");
    }

    @Test
    void construction_nullNamespaceAllowed() {
        var decl = new StructuredDeclaration(null, "assignment", Map.of());
        assertThat(decl.namespace()).isNull();
    }

    @Test
    void construction_nullTemplateNameThrows() {
        assertThatThrownBy(() -> new StructuredDeclaration(null, null, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void construction_blankTemplateNameThrows() {
        assertThatThrownBy(() -> new StructuredDeclaration(null, "  ", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void construction_nullFieldsDefaultsToEmptyMap() {
        var decl = new StructuredDeclaration(null, "approval", null);
        assertThat(decl.fields()).isEmpty();
    }

    @Test
    void fields_areImmutable() {
        var fields = new HashMap<String, String>();
        fields.put("key", "value");
        var decl = new StructuredDeclaration(null, "test", fields);
        assertThatThrownBy(() -> decl.fields().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
