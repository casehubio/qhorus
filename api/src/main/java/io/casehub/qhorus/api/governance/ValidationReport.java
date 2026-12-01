package io.casehub.qhorus.api.governance;

import java.util.List;

public record ValidationReport(
    String namespace,
    List<CandidateValidation> candidates,
    int passCount,
    int failCount,
    List<CollisionDetail> collisions
) {}
