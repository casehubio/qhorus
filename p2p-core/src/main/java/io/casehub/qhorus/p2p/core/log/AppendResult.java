package io.casehub.qhorus.p2p.core.log;

public record AppendResult(Status status, EventLogEntry entry,
                           EquivocationProof equivocationProof) {

    public enum Status { ACCEPTED, REJECTED, EQUIVOCATION_DETECTED }

    public static AppendResult accepted(EventLogEntry entry) {
        return new AppendResult(Status.ACCEPTED, entry, null);
    }

    public static AppendResult rejected(EventLogEntry entry) {
        return new AppendResult(Status.REJECTED, entry, null);
    }

    public static AppendResult equivocation(EventLogEntry entry,
                                            EquivocationProof proof) {
        return new AppendResult(Status.EQUIVOCATION_DETECTED, entry, proof);
    }
}
