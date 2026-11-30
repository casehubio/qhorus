package io.casehub.qhorus.api.governance;

import java.util.List;

import io.casehub.qhorus.api.governance.GovernanceActTemplate.Field;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.FieldType;
import io.casehub.qhorus.api.message.MessageType;

/**
 * The initial governance act templates — the practical first slice of the catalogue.
 *
 * <p>Three templates covering the most common governance acts in multi-agent
 * coordination: vote, approval, and assignment. Additional templates are added
 * as the system observes what governance acts actually occur in practice.
 *
 * <p>Refs casehubio/qhorus#551, #548.
 */
public final class BuiltInGovernanceActs {

    private BuiltInGovernanceActs() {}

    public static final GovernanceActTemplate VOTE = new GovernanceActTemplate(
            "governance:review",
            "vote",
            List.of(
                    new Field("decision", FieldType.STRING, true),
                    new Field("subject", FieldType.STRING, false),
                    new Field("rationale", FieldType.STRING, false)),
            List.of(MessageType.DONE, MessageType.RESPONSE));

    public static final GovernanceActTemplate APPROVAL = new GovernanceActTemplate(
            "governance:review",
            "approval",
            List.of(
                    new Field("item", FieldType.STRING, true),
                    new Field("reason", FieldType.STRING, false),
                    new Field("conditions", FieldType.STRING, false)),
            List.of(MessageType.DONE, MessageType.RESPONSE));

    public static final GovernanceActTemplate ASSIGNMENT = new GovernanceActTemplate(
            "governance:task",
            "assignment",
            List.of(
                    new Field("task", FieldType.STRING, true),
                    new Field("assignee", FieldType.STRING, false),
                    new Field("deadline", FieldType.STRING, false)),
            List.of(MessageType.COMMAND));

    public static final List<GovernanceActTemplate> ALL = List.of(VOTE, APPROVAL, ASSIGNMENT);
}
