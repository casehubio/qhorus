package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateMatch;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
@TestTransaction
class CorpusExpansionIntegrationTest {

    @Inject CorpusCandidateStore candidateStore;
    @Inject CorpusApprovalService approvalService;
    @Inject InMemoryTemplateRegistry registry;

    @Test
    void fullPipeline_stage_approve_hotLoad() {
        CorpusCandidate staged = candidateStore.put(new CorpusCandidate(
                null, "governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED, null, List.of(),
                null, "test-actor", null, null, "default", null, null));

        CorpusCandidate approved = approvalService.approve(staged.id(), null, "reviewer");

        assertThat(approved.status()).isEqualTo(CandidateStatus.APPROVED);
        TemplateMatch match = registry.match("governance:task",
                "__test_assignee__, urgently please handle __test_task__");
        assertThat(match).isInstanceOf(TemplateMatch.Matched.class);
    }

    @Test
    void reject_setsRejectionReason() {
        CorpusCandidate staged = candidateStore.put(new CorpusCandidate(
                null, "governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED, null, List.of(),
                null, "test-actor", null, null, "default", null, null));

        CorpusCandidate rejected = approvalService.reject(staged.id(), "Duplicate", "reviewer");

        assertThat(rejected.status()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("Duplicate");
    }
}
