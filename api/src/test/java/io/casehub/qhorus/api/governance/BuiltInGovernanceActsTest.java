package io.casehub.qhorus.api.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;

class BuiltInGovernanceActsTest {

    @Test
    void vote_hasCorrectNamespaceAndName() {
        assertEquals("governance:review", BuiltInGovernanceActs.VOTE.namespace());
        assertEquals("vote", BuiltInGovernanceActs.VOTE.name());
    }

    @Test
    void vote_hasDecisionAsRequiredField() {
        var decision = BuiltInGovernanceActs.VOTE.fields().stream()
                .filter(f -> f.name().equals("decision"))
                .findFirst()
                .orElseThrow();
        assertTrue(decision.required());
    }

    @Test
    void vote_hasSubjectAndRationaleAsOptional() {
        var fields = BuiltInGovernanceActs.VOTE.fields();
        assertFalse(fields.stream().filter(f -> f.name().equals("subject")).findFirst().orElseThrow().required());
        assertFalse(fields.stream().filter(f -> f.name().equals("rationale")).findFirst().orElseThrow().required());
    }

    @Test
    void vote_applicableToDoneAndResponse() {
        assertTrue(BuiltInGovernanceActs.VOTE.applicableTypes().contains(MessageType.DONE));
        assertTrue(BuiltInGovernanceActs.VOTE.applicableTypes().contains(MessageType.RESPONSE));
        assertFalse(BuiltInGovernanceActs.VOTE.applicableTypes().contains(MessageType.COMMAND));
    }

    @Test
    void approval_hasItemAsRequiredField() {
        var item = BuiltInGovernanceActs.APPROVAL.fields().stream()
                .filter(f -> f.name().equals("item"))
                .findFirst()
                .orElseThrow();
        assertTrue(item.required());
    }

    @Test
    void assignment_applicableToCommand() {
        assertTrue(BuiltInGovernanceActs.ASSIGNMENT.applicableTypes().contains(MessageType.COMMAND));
        assertFalse(BuiltInGovernanceActs.ASSIGNMENT.applicableTypes().contains(MessageType.DONE));
    }

    @Test
    void assignment_hasTaskAsRequiredField() {
        var task = BuiltInGovernanceActs.ASSIGNMENT.fields().stream()
                .filter(f -> f.name().equals("task"))
                .findFirst()
                .orElseThrow();
        assertTrue(task.required());
    }

    @Test
    void all_containsElevenTemplates() {
        assertEquals(11, BuiltInGovernanceActs.ALL.size());
    }

    @Test
    void all_hasNoDuplicateQualifiedNames() {
        var names = BuiltInGovernanceActs.ALL.stream()
                .map(GovernanceActTemplate::qualifiedName)
                .toList();
        assertEquals(names.size(), new java.util.HashSet<>(names).size());
    }

    @Test
    void all_containsVoteApprovalAssignment() {
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.VOTE));
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.APPROVAL));
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.ASSIGNMENT));
    }

    @Test
    void completionReport_applicableToDone() {
        assertEquals("governance:task", BuiltInGovernanceActs.COMPLETION_REPORT.namespace());
        assertEquals("completion_report", BuiltInGovernanceActs.COMPLETION_REPORT.name());
        assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.applicableTypes().contains(MessageType.DONE));
        assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.fields().stream()
                .filter(f -> f.name().equals("task")).findFirst().orElseThrow().required());
        assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.fields().stream()
                .filter(f -> f.name().equals("outcome")).findFirst().orElseThrow().required());
    }

    @Test
    void reviewRequest_applicableToQuery() {
        assertEquals("governance:review", BuiltInGovernanceActs.REVIEW_REQUEST.namespace());
        assertTrue(BuiltInGovernanceActs.REVIEW_REQUEST.applicableTypes().contains(MessageType.QUERY));
    }

    @Test
    void escalation_applicableToCommand() {
        assertEquals("governance:escalation", BuiltInGovernanceActs.ESCALATION.namespace());
        assertTrue(BuiltInGovernanceActs.ESCALATION.applicableTypes().contains(MessageType.COMMAND));
    }

    @Test
    void proposal_applicableToPropose() {
        assertEquals("governance:negotiation", BuiltInGovernanceActs.PROPOSAL.namespace());
        assertTrue(BuiltInGovernanceActs.PROPOSAL.applicableTypes().contains(MessageType.PROPOSE));
    }

    @Test
    void rejection_applicableToDecline() {
        assertEquals("governance:review", BuiltInGovernanceActs.REJECTION.namespace());
        assertTrue(BuiltInGovernanceActs.REJECTION.applicableTypes().contains(MessageType.DECLINE));
    }

    @Test
    void delegation_applicableToHandoff() {
        assertEquals("governance:task", BuiltInGovernanceActs.DELEGATION.namespace());
        assertTrue(BuiltInGovernanceActs.DELEGATION.applicableTypes().contains(MessageType.HANDOFF));
    }

    @Test
    void implicitCommitment_hasEmptyApplicableTypes() {
        assertEquals("governance:implicit", BuiltInGovernanceActs.IMPLICIT_COMMITMENT.namespace());
        assertTrue(BuiltInGovernanceActs.IMPLICIT_COMMITMENT.applicableTypes().isEmpty());
        assertTrue(BuiltInGovernanceActs.IMPLICIT_COMMITMENT.fields().stream()
                .filter(f -> f.name().equals("action")).findFirst().orElseThrow().required());
    }

    @Test
    void implicitAgreement_hasEmptyApplicableTypes() {
        assertEquals("governance:implicit", BuiltInGovernanceActs.IMPLICIT_AGREEMENT.namespace());
        assertTrue(BuiltInGovernanceActs.IMPLICIT_AGREEMENT.applicableTypes().isEmpty());
    }
}
