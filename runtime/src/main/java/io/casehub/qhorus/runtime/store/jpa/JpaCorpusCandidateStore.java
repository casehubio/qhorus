package io.casehub.qhorus.runtime.store.jpa;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusCandidateEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class JpaCorpusCandidateStore implements CorpusCandidateStore {

    @Inject
    CurrentPrincipal currentPrincipal;

    @Inject
    @io.quarkus.hibernate.orm.PersistenceUnit("qhorus")
    EntityManager em;

    @Override
    @Transactional
    public CorpusCandidate put(CorpusCandidate candidate) {
        CorpusCandidateEntity e = CorpusCandidateEntity.fromDomain(candidate);
        if (e.tenancyId == null) {e.tenancyId = currentPrincipal.tenancyId();}
        if (e.id == null) {
            e.id = java.util.UUID.randomUUID();
            if (e.createdAt == null) {e.createdAt = java.time.Instant.now();}
            em.persist(e);
        } else {
            e = em.merge(e);
        }
        return e.toDomain();
    }

    @Override
    public Optional<CorpusCandidate> find(UUID id) {
        CorpusCandidateEntity e = em.find(CorpusCandidateEntity.class, id);
        return e != null ? Optional.of(e.toDomain()) : Optional.empty();
    }

    @Override
    public List<CorpusCandidate> findByStatus(CandidateStatus status) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.status = ?1 AND e.tenancyId = ?2",
                        CorpusCandidateEntity.class)
                .setParameter(1, status).setParameter(2, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespace(String namespace) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.namespace = ?1 AND e.tenancyId = ?2",
                        CorpusCandidateEntity.class)
                .setParameter(1, namespace).setParameter(2, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.namespace = ?1 AND e.status = ?2 AND e.tenancyId = ?3",
                        CorpusCandidateEntity.class)
                .setParameter(1, namespace).setParameter(2, status).setParameter(3, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findApproved() {
        return findByStatus(CandidateStatus.APPROVED);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        CorpusCandidateEntity e = em.find(CorpusCandidateEntity.class, id);
        if (e != null) em.remove(e);
    }
}
