package io.casehub.qhorus.persistence.memory;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Alternative
@Priority(1)
@ApplicationScoped
public class InMemoryCorpusCandidateStore implements CorpusCandidateStore {

    private final Map<UUID, CorpusCandidate> store = new ConcurrentHashMap<>();

    @Override
    public CorpusCandidate put(CorpusCandidate candidate) {
        UUID id = candidate.id() != null ? candidate.id() : UUID.randomUUID();
        Instant now = Instant.now();
        CorpusCandidate stored = new CorpusCandidate(
                id, candidate.namespace(), candidate.templateName(), candidate.pattern(),
                candidate.candidateType(), candidate.status(), candidate.variables(),
                candidate.applicableTypes(), candidate.sourceMessageId(),
                candidate.createdBy(), candidate.reviewedBy(), candidate.rejectionReason(),
                candidate.tenancyId(), candidate.createdAt() != null ? candidate.createdAt() : now,
                candidate.reviewedAt());
        store.put(id, stored);
        return stored;
    }

    @Override
    public Optional<CorpusCandidate> find(UUID id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public List<CorpusCandidate> findByStatus(CandidateStatus status) {
        return store.values().stream().filter(c -> c.status() == status).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespace(String namespace) {
        return store.values().stream().filter(c -> c.namespace().equals(namespace)).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status) {
        return store.values().stream()
                .filter(c -> c.namespace().equals(namespace) && c.status() == status)
                .toList();
    }

    @Override
    public List<CorpusCandidate> findApproved() {
        return findByStatus(CandidateStatus.APPROVED);
    }

    @Override
    public void delete(UUID id) {
        store.remove(id);
    }

    public void clear() {
        store.clear();
    }
}
