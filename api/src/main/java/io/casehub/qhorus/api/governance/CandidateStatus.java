package io.casehub.qhorus.api.governance;

public enum CandidateStatus {
    STAGED, APPROVED, REJECTED, DEACTIVATED;

    public boolean isTerminal() {
        return this == REJECTED || this == DEACTIVATED;
    }

    public boolean isActive() {
        return this == APPROVED;
    }
}
