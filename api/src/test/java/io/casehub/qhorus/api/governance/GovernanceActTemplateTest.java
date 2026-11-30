package io.casehub.qhorus.api.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.casehub.qhorus.api.governance.GovernanceActTemplate.Field;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.FieldType;
import io.casehub.qhorus.api.message.MessageType;

class GovernanceActTemplateTest {

    @Test
    void template_fieldsAreImmutable() {
        var template = new GovernanceActTemplate(
                "ns", "name",
                List.of(new Field("f1", FieldType.STRING, true)),
                List.of(MessageType.DONE));

        assertThrows(UnsupportedOperationException.class,
                () -> template.fields().add(new Field("f2", FieldType.STRING, false)));
    }

    @Test
    void template_applicableTypesAreImmutable() {
        var template = new GovernanceActTemplate(
                "ns", "name", List.of(), List.of(MessageType.DONE));

        assertThrows(UnsupportedOperationException.class,
                () -> template.applicableTypes().add(MessageType.COMMAND));
    }

    @Test
    void template_nullFieldsDefaultToEmptyList() {
        var template = new GovernanceActTemplate("ns", "name", null, null);

        assertTrue(template.fields().isEmpty());
        assertTrue(template.applicableTypes().isEmpty());
    }

    @Test
    void template_requiresNamespaceAndName() {
        assertThrows(NullPointerException.class,
                () -> new GovernanceActTemplate(null, "name", List.of(), List.of()));
        assertThrows(NullPointerException.class,
                () -> new GovernanceActTemplate("ns", null, List.of(), List.of()));
    }

    @Test
    void field_defaultsTypeToString() {
        var field = new Field("f", null, true);
        assertEquals(FieldType.STRING, field.type());
    }

    @Test
    void field_requiresName() {
        assertThrows(NullPointerException.class,
                () -> new Field(null, FieldType.STRING, true));
    }

    @Test
    void qualifiedName_combinesNamespaceAndName() {
        var template = new GovernanceActTemplate("governance:review", "vote", List.of(), List.of());
        assertEquals("governance:review:vote", template.qualifiedName());
    }
}
