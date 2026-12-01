package io.casehub.qhorus.persistence.memory.contract;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class CorpusCandidateStoreContractTest {

    protected abstract CorpusCandidateStore store();

    protected abstract void reset();

    @BeforeEach
    void beforeEach() {
        reset();
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      CandidateStatus status, CandidateType type) {
        return new CorpusCandidate(null, namespace, templateName,
                "${assignee} handles ${task}", type, status, null, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }

    @Test
    void put_assignsId_whenNull() {
        CorpusCandidate result = store().put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(result.id()).isNotNull();
    }

    @Test
    void put_assignsCreatedAt_whenNull() {
        CorpusCandidate result = store().put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(result.createdAt()).isNotNull();
    }

    @Test
    void find_returnsCandidate_whenExists() {
        CorpusCandidate stored = store().put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(store().find(stored.id())).isPresent();
    }

    @Test
    void find_returnsEmpty_whenAbsent() {
        assertThat(store().find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findByStatus_filtersCorrectly() {
        store().put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        store().put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        assertThat(store().findByStatus(CandidateStatus.STAGED)).hasSize(1);
        assertThat(store().findByStatus(CandidateStatus.APPROVED)).hasSize(1);
        assertThat(store().findByStatus(CandidateStatus.REJECTED)).isEmpty();
    }

    @Test
    void findByNamespace_filtersCorrectly() {
        store().put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        store().put(candidate("governance:review", "vote", CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(store().findByNamespace("governance:task")).hasSize(1);
        assertThat(store().findByNamespace("governance:review")).hasSize(1);
        assertThat(store().findByNamespace("governance:other")).isEmpty();
    }

    @Test
    void findByNamespaceAndStatus_combinesFilters() {
        store().put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        store().put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        store().put(candidate("governance:review", "vote", CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(store().findByNamespaceAndStatus("governance:task", CandidateStatus.STAGED)).hasSize(1);
        assertThat(store().findByNamespaceAndStatus("governance:task", CandidateStatus.APPROVED)).hasSize(1);
        assertThat(store().findByNamespaceAndStatus("governance:review", CandidateStatus.APPROVED)).isEmpty();
    }

    @Test
    void findApproved_returnsOnlyApproved() {
        store().put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        store().put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        assertThat(store().findApproved()).hasSize(1);
        assertThat(store().findApproved().get(0).status()).isEqualTo(CandidateStatus.APPROVED);
    }

    @Test
    void delete_removesCandidate() {
        CorpusCandidate stored = store().put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        store().delete(stored.id());
        assertThat(store().find(stored.id())).isEmpty();
    }

    @Test
    void put_updatesExistingCandidate() {
        CorpusCandidate stored = store().put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        CorpusCandidate updated = new CorpusCandidate(stored.id(), stored.namespace(),
                stored.templateName(), stored.pattern(), stored.candidateType(),
                CandidateStatus.APPROVED, stored.variables(), stored.applicableTypes(),
                stored.sourceMessageId(), stored.createdBy(), "reviewer",
                null, stored.tenancyId(), stored.createdAt(), java.time.Instant.now());
        store().put(updated);
        assertThat(store().find(stored.id()).get().status()).isEqualTo(CandidateStatus.APPROVED);
    }
}
