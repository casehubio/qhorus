package io.casehub.qhorus.api.store;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CorpusCandidateStore {

    CorpusCandidate put(CorpusCandidate candidate);

    Optional<CorpusCandidate> find(UUID id);

    List<CorpusCandidate> findByStatus(CandidateStatus status);

    List<CorpusCandidate> findByNamespace(String namespace);

    List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status);

    List<CorpusCandidate> findApproved();

    void delete(UUID id);
}
