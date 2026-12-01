package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.message.MessageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

@Entity(name = "CorpusCandidate")
@Table(name = "corpus_candidate")
public class CorpusCandidateEntity {

    @Id
    public UUID id;

    @Column(nullable = false)
    public String namespace;

    @Column(name = "template_name", nullable = false)
    public String templateName;

    @Column(nullable = false, columnDefinition = "TEXT")
    public String pattern;

    @Enumerated(EnumType.STRING)
    @Column(name = "candidate_type", nullable = false)
    public CandidateType candidateType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public CandidateStatus status;

    @Column(columnDefinition = "TEXT")
    public String variables;

    @Column(name = "applicable_types")
    public String applicableTypes;

    @Column(name = "source_message_id")
    public Long sourceMessageId;

    @Column(name = "created_by", nullable = false)
    public String createdBy;

    @Column(name = "reviewed_by")
    public String reviewedBy;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    public String rejectionReason;

    @Column(name = "tenancy_id", nullable = false)
    public String tenancyId;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "reviewed_at")
    public Instant reviewedAt;

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
        if (tenancyId == null) tenancyId = "default";
    }

    public CorpusCandidate toDomain() {
        List<MessageType> types = applicableTypes != null && !applicableTypes.isBlank()
                ? MessageType.parseTypes(applicableTypes).stream().toList()
                : List.of();
        return new CorpusCandidate(id, namespace, templateName, pattern,
                candidateType, status, variables, types, sourceMessageId,
                createdBy, reviewedBy, rejectionReason, tenancyId, createdAt, reviewedAt);
    }

    public static CorpusCandidateEntity fromDomain(CorpusCandidate c) {
        CorpusCandidateEntity e = new CorpusCandidateEntity();
        e.id = c.id();
        e.namespace = c.namespace();
        e.templateName = c.templateName();
        e.pattern = c.pattern();
        e.candidateType = c.candidateType();
        e.status = c.status();
        e.variables = c.variables();
        e.applicableTypes = c.applicableTypes() != null && !c.applicableTypes().isEmpty()
                ? MessageType.serializeTypes(new LinkedHashSet<>(c.applicableTypes()))
                : null;
        e.sourceMessageId = c.sourceMessageId();
        e.createdBy = c.createdBy();
        e.reviewedBy = c.reviewedBy();
        e.rejectionReason = c.rejectionReason();
        e.tenancyId = c.tenancyId();
        e.createdAt = c.createdAt();
        e.reviewedAt = c.reviewedAt();
        return e;
    }
}
