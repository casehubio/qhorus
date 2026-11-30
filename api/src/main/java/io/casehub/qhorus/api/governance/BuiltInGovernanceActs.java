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

    public static final GovernanceActTemplate COMPLETION_REPORT = new GovernanceActTemplate(
            "governance:task",
            "completion_report",
            List.of(
                    new Field("task", FieldType.STRING, true),
                    new Field("outcome", FieldType.STRING, true),
                    new Field("evidence", FieldType.STRING, false)),
            List.of(MessageType.DONE));

    public static final GovernanceActTemplate REVIEW_REQUEST = new GovernanceActTemplate(
            "governance:review",
            "review_request",
            List.of(
                    new Field("artifact", FieldType.STRING, true),
                    new Field("scope", FieldType.STRING, true),
                    new Field("criteria", FieldType.STRING, false)),
            List.of(MessageType.QUERY));

    public static final GovernanceActTemplate ESCALATION = new GovernanceActTemplate(
            "governance:escalation",
            "escalation",
            List.of(
                    new Field("issue", FieldType.STRING, true),
                    new Field("level", FieldType.STRING, true),
                    new Field("reason", FieldType.STRING, false)),
            List.of(MessageType.COMMAND));

    public static final GovernanceActTemplate PROPOSAL = new GovernanceActTemplate(
            "governance:negotiation",
            "proposal",
            List.of(
                    new Field("action", FieldType.STRING, true),
                    new Field("justification", FieldType.STRING, true),
                    new Field("deadline", FieldType.STRING, false),
                    new Field("alternatives", FieldType.STRING, false)),
            List.of(MessageType.PROPOSE));

    public static final GovernanceActTemplate REJECTION = new GovernanceActTemplate(
            "governance:review",
            "rejection",
            List.of(
                    new Field("reason", FieldType.STRING, true),
                    new Field("alternative_suggested", FieldType.STRING, false),
                    new Field("scope", FieldType.STRING, false)),
            List.of(MessageType.DECLINE));

    public static final GovernanceActTemplate DELEGATION = new GovernanceActTemplate(
            "governance:task",
            "delegation",
            List.of(
                    new Field("task", FieldType.STRING, true),
                    new Field("delegate", FieldType.STRING, true),
                    new Field("context", FieldType.STRING, false),
                    new Field("constraints", FieldType.STRING, false)),
            List.of(MessageType.HANDOFF));

    public static final GovernanceActTemplate IMPLICIT_COMMITMENT = new GovernanceActTemplate(
            "governance:implicit",
            "implicit_commitment",
            List.of(
                    new Field("action", FieldType.STRING, true),
                    new Field("deadline", FieldType.STRING, false),
                    new Field("subject", FieldType.STRING, false)),
            List.of());

    public static final GovernanceActTemplate IMPLICIT_AGREEMENT = new GovernanceActTemplate(
            "governance:implicit",
            "implicit_agreement",
            List.of(
                    new Field("topic", FieldType.STRING, true),
                    new Field("scope", FieldType.STRING, false)),
            List.of());

    public static final List<GovernanceActTemplate> ALL = List.of(
            VOTE, APPROVAL, ASSIGNMENT,
            COMPLETION_REPORT, REVIEW_REQUEST, ESCALATION,
            PROPOSAL, REJECTION, DELEGATION,
            IMPLICIT_COMMITMENT, IMPLICIT_AGREEMENT);
}
