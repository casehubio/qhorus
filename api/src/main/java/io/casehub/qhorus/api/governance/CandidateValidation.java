package io.casehub.qhorus.api.governance;

import java.util.UUID;

public record CandidateValidation(UUID candidateId, String pattern, boolean passed, String failureReason) {}
