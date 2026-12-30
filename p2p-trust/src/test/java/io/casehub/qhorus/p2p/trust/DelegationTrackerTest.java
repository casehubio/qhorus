package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DelegationTrackerTest {

    @Test
    void depth1Allowed() {
        var tracker = new DelegationTracker(true);
        assertThat(tracker.recordDelegation("c1", "A", "B")).isTrue();
        assertThat(tracker.depth("c1")).isEqualTo(1);
    }

    @Test
    void depth2Allowed() {
        var tracker = new DelegationTracker(true);
        tracker.recordDelegation("c1", "A", "B");
        assertThat(tracker.recordDelegation("c1", "B", "C")).isTrue();
        assertThat(tracker.depth("c1")).isEqualTo(2);
    }

    @Test
    void depth3RejectedInPseudonymousMode() {
        var tracker = new DelegationTracker(true);
        tracker.recordDelegation("c1", "A", "B");
        tracker.recordDelegation("c1", "B", "C");
        assertThat(tracker.recordDelegation("c1", "C", "D")).isFalse();
        assertThat(tracker.depth("c1")).isEqualTo(2);
    }

    @Test
    void depth3AllowedInIdentifiedMode() {
        var tracker = new DelegationTracker(false);
        tracker.recordDelegation("c1", "A", "B");
        tracker.recordDelegation("c1", "B", "C");
        assertThat(tracker.recordDelegation("c1", "C", "D")).isTrue();
        assertThat(tracker.depth("c1")).isEqualTo(3);
    }

    @Test
    void independentCommitmentsTrackedSeparately() {
        var tracker = new DelegationTracker(true);
        tracker.recordDelegation("c1", "A", "B");
        tracker.recordDelegation("c2", "X", "Y");
        assertThat(tracker.depth("c1")).isEqualTo(1);
        assertThat(tracker.depth("c2")).isEqualTo(1);
    }

    @Test
    void unknownCommitmentHasZeroDepth() {
        var tracker = new DelegationTracker(true);
        assertThat(tracker.depth("unknown")).isZero();
    }
}
