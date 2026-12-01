package io.casehub.qhorus.api.governance;

import io.casehub.qhorus.api.message.MessageType;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record CorpusCandidate(
    UUID id,
    String namespace,
    String templateName,
    String pattern,
    CandidateType candidateType,
    CandidateStatus status,
    String variables,
    List<MessageType> applicableTypes,
    Long sourceMessageId,
    String createdBy,
    String reviewedBy,
    String rejectionReason,
    String tenancyId,
    Instant createdAt,
    Instant reviewedAt
) {
    public CorpusCandidate {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(templateName, "templateName");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(candidateType, "candidateType");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdBy, "createdBy");
        applicableTypes = applicableTypes != null ? List.copyOf(applicableTypes) : List.of();
    }
}
