package io.casehub.qhorus.p2p.core.commitment;

import io.casehub.qhorus.api.message.CommitmentState;
import org.junit.jupiter.api.Test;

import static io.casehub.qhorus.api.message.CommitmentState.*;
import static org.junit.jupiter.api.Assertions.*;

class CommitmentConflictResolverTest {

    private final CommitmentConflictResolver resolver = new CommitmentConflictResolver();

    @Test
    void fulfilled_wins_over_expired() {
        assertEquals(FULFILLED, resolver.resolve(FULFILLED, EXPIRED));
        assertEquals(FULFILLED, resolver.resolve(EXPIRED, FULFILLED));
    }

    @Test
    void declined_wins_over_expired() {
        assertEquals(DECLINED, resolver.resolve(DECLINED, EXPIRED));
        assertEquals(DECLINED, resolver.resolve(EXPIRED, DECLINED));
    }

    @Test
    void failed_wins_over_expired() {
        assertEquals(FAILED, resolver.resolve(FAILED, EXPIRED));
        assertEquals(FAILED, resolver.resolve(EXPIRED, FAILED));
    }

    @Test
    void fulfilled_wins_over_declined() {
        assertEquals(FULFILLED, resolver.resolve(FULFILLED, DECLINED));
        assertEquals(FULFILLED, resolver.resolve(DECLINED, FULFILLED));
    }

    @Test
    void fulfilled_wins_over_failed() {
        assertEquals(FULFILLED, resolver.resolve(FULFILLED, FAILED));
        assertEquals(FULFILLED, resolver.resolve(FAILED, FULFILLED));
    }

    @Test
    void expired_is_lowest_priority_terminal() {
        for (CommitmentState terminal : new CommitmentState[]{FULFILLED, DECLINED, FAILED, DELEGATED}) {
            assertEquals(terminal, resolver.resolve(EXPIRED, terminal));
            assertEquals(terminal, resolver.resolve(terminal, EXPIRED));
        }
    }

    @Test
    void same_state_is_idempotent() {
        for (CommitmentState state : CommitmentState.values()) {
            assertEquals(state, resolver.resolve(state, state));
        }
    }

    @Test
    void terminal_wins_over_active() {
        assertEquals(FULFILLED, resolver.resolve(OPEN, FULFILLED));
        assertEquals(FULFILLED, resolver.resolve(ACKNOWLEDGED, FULFILLED));
        assertEquals(EXPIRED, resolver.resolve(OPEN, EXPIRED));
    }

    @Test
    void acknowledged_advances_from_open() {
        assertEquals(ACKNOWLEDGED, resolver.resolve(OPEN, ACKNOWLEDGED));
    }
}
