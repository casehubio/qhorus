package io.casehub.qhorus.api.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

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
    void all_containsThreeTemplates() {
        assertEquals(3, BuiltInGovernanceActs.ALL.size());
    }

    @Test
    void all_containsVoteApprovalAssignment() {
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.VOTE));
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.APPROVAL));
        assertTrue(BuiltInGovernanceActs.ALL.contains(BuiltInGovernanceActs.ASSIGNMENT));
    }
}
