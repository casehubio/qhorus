package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorpusApprovalServiceTest {

    private final Map<UUID, CorpusCandidate> storeData = new ConcurrentHashMap<>();
    private CorpusCandidateStore candidateStore;
    private InMemoryTemplateRegistry registry;
    private GovernanceActCatalogue catalogue;
    private CorpusCandidateValidator validator;
    private CorpusApprovalService service;

    @BeforeEach
    void setUp() {
        storeData.clear();
        candidateStore = new CorpusCandidateStore() {
            @Override public CorpusCandidate put(CorpusCandidate c) {
                UUID id = c.id() != null ? c.id() : UUID.randomUUID();
                CorpusCandidate stored = new CorpusCandidate(id, c.namespace(), c.templateName(),
                        c.pattern(), c.candidateType(), c.status(), c.variables(),
                        c.applicableTypes(), c.sourceMessageId(), c.createdBy(),
                        c.reviewedBy(), c.rejectionReason(), c.tenancyId(),
                        c.createdAt() != null ? c.createdAt() : Instant.now(), c.reviewedAt());
                storeData.put(id, stored);
                return stored;
            }
            @Override public Optional<CorpusCandidate> find(UUID id) { return Optional.ofNullable(storeData.get(id)); }
            @Override public List<CorpusCandidate> findByStatus(io.casehub.qhorus.api.governance.CandidateStatus s) {
                return storeData.values().stream().filter(c -> c.status() == s).toList();
            }
            @Override public List<CorpusCandidate> findByNamespace(String ns) {
                return storeData.values().stream().filter(c -> c.namespace().equals(ns)).toList();
            }
            @Override public List<CorpusCandidate> findByNamespaceAndStatus(String ns, io.casehub.qhorus.api.governance.CandidateStatus s) {
                return storeData.values().stream().filter(c -> c.namespace().equals(ns) && c.status() == s).toList();
            }
            @Override public List<CorpusCandidate> findApproved() { return findByStatus(CandidateStatus.APPROVED); }
            @Override public void delete(UUID id) { storeData.remove(id); }
        };

        registry = new InMemoryTemplateRegistry();
        InputStream is = getClass().getClassLoader()
                .getResourceAsStream("corpus/governance/task.corpus.yaml");
        registry.register(CorpusLoader.loadNamespace(is));
        catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        validator = new CorpusCandidateValidator(0.8);
        service = new CorpusApprovalService(candidateStore, validator, registry, catalogue);
    }

    @Test
    void approve_movesToApproved_andHotLoads() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        CorpusCandidate result = service.approve(staged.id(), null, "reviewer-1");

        assertThat(result.status()).isEqualTo(CandidateStatus.APPROVED);
        assertThat(result.reviewedBy()).isEqualTo("reviewer-1");
        var match = registry.match("governance:task",
                "__test_assignee__, urgently please handle __test_task__");
        assertThat(match).isInstanceOf(io.casehub.template.registry.TemplateMatch.Matched.class);
    }

    @Test
    void approve_namespace_requiresRationale() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:new", "new_act",
                "introducing ${concept} to the team",
                CandidateType.NAMESPACE, CandidateStatus.STAGED));

        assertThatThrownBy(() -> service.approve(staged.id(), null, "reviewer-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rationale");
    }

    @Test
    void approve_namespace_succeedsWithRationale() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:new", "new_act",
                "introducing ${concept} to the team",
                CandidateType.NAMESPACE, CandidateStatus.STAGED));

        CorpusCandidate result = service.approve(staged.id(), "New domain needed", "reviewer-1");

        assertThat(result.status()).isEqualTo(CandidateStatus.APPROVED);
        assertThat(registry.namespaces()).contains("governance:new");
    }

    @Test
    void deactivate_removesFromRegistry() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));
        service.approve(staged.id(), null, "reviewer-1");
        assertThat(storeData.get(staged.id()).status()).isEqualTo(CandidateStatus.APPROVED);

        CorpusCandidate deactivated = service.deactivate(staged.id(), "reviewer-1");

        assertThat(deactivated.status()).isEqualTo(CandidateStatus.DEACTIVATED);
    }

    @Test
    void reject_setsRejectionReason() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        CorpusCandidate rejected = service.reject(staged.id(), "Duplicate intent", "reviewer-1");

        assertThat(rejected.status()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("Duplicate intent");
    }

    @Test
    void approveValidated_approvesPassingCandidates() {
        candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));
        candidateStore.put(candidate("governance:task", "assignment",
                "${assignee} ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        var result = service.approveValidated("governance:task", "reviewer-1");

        assertThat(result.approvedCount()).isEqualTo(1);
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).failureReason()).contains("literal anchor");
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      String pattern, CandidateType type,
                                      CandidateStatus status) {
        return new CorpusCandidate(null, namespace, templateName, pattern,
                type, status, null, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }
}
