package io.casehub.qhorus.api.governance;

import java.util.List;
import java.util.UUID;

public record ApprovalResult(
    int approvedCount,
    int skippedCount,
    List<UUID> approvedIds,
    List<CandidateValidation> failures
) {}
