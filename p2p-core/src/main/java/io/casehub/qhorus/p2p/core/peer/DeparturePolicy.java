package io.casehub.qhorus.p2p.core.peer;

import java.time.Duration;

public record DeparturePolicy(Duration gracePeriod, boolean transferCommitments) {

    public static DeparturePolicy defaults() {
        return new DeparturePolicy(Duration.ofSeconds(30), true);
    }
}
