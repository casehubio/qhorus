package io.casehub.qhorus.api.governance;

import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Objects;

/**
 * A governance act template — a structured act that can be extracted from agent prose.
 *
 * <p>The speech act taxonomy (10 message types) describes WHAT kind of communication
 * happened. Governance act templates describe WHAT was decided, agreed, assigned, or
 * committed within that communication. The template catalogue is the content-level
 * complement to the speech act taxonomy.
 *
 * <p>Templates feed multiple extraction strategies (NLP_DETECT, MCP_STRUCTURED,
 * CORPUS_MATCH) configured per channel. The template itself is strategy-agnostic.
 *
 * @param namespace grouping — e.g. {@code "governance:review"}, {@code "governance:task"}
 * @param name the specific act — e.g. {@code "vote"}, {@code "approval"}, {@code "assignment"}
 * @param fields named extraction targets with type and optionality
 * @param applicableTypes which speech act types this template is valid within
 */
public record GovernanceActTemplate(
        String namespace,
        String name,
        List<Field> fields,
        List<MessageType> applicableTypes) {

    public GovernanceActTemplate {
        Objects.requireNonNull(namespace);
        Objects.requireNonNull(name);
        fields = fields != null ? List.copyOf(fields) : List.of();
        applicableTypes = applicableTypes != null ? List.copyOf(applicableTypes) : List.of();
    }

    public String qualifiedName() {
        return namespace + ":" + name;
    }


    /**
     * @param name field name used as a key in the extracted JSON
     * @param type expected value type (for documentation and validation)
     * @param required whether extraction must produce this field for a match to be valid
     */
    public record Field(String name, FieldType type, boolean required) {

        public Field {
            Objects.requireNonNull(name);
            type = type != null ? type : FieldType.STRING;
        }
    }

    public enum FieldType {
        STRING,
        BOOLEAN,
        NUMBER
    }
}
