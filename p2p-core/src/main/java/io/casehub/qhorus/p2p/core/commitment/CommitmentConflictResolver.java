package io.casehub.qhorus.p2p.core.commitment;

import io.casehub.qhorus.api.message.CommitmentState;

import java.util.Map;

public class CommitmentConflictResolver {

    private static final Map<CommitmentState, Integer> TERMINAL_PRECEDENCE = Map.of(
            CommitmentState.FULFILLED, 4,
            CommitmentState.DELEGATED, 3,
            CommitmentState.DECLINED, 2,
            CommitmentState.FAILED, 1,
            CommitmentState.EXPIRED, 0
    );

    public CommitmentState resolve(CommitmentState current, CommitmentState incoming) {
        if (current == incoming) return current;

        boolean currentTerminal = isTerminal(current);
        boolean incomingTerminal = isTerminal(incoming);

        if (!currentTerminal && !incomingTerminal) {
            return progressionOrder(current) >= progressionOrder(incoming) ? current : incoming;
        }
        if (currentTerminal && !incomingTerminal) {
            return current;
        }
        if (!currentTerminal && incomingTerminal) {
            return incoming;
        }
        int currentPrec = TERMINAL_PRECEDENCE.getOrDefault(current, -1);
        int incomingPrec = TERMINAL_PRECEDENCE.getOrDefault(incoming, -1);
        return currentPrec >= incomingPrec ? current : incoming;
    }

    public boolean isTerminal(CommitmentState state) {
        return TERMINAL_PRECEDENCE.containsKey(state);
    }

    private static int progressionOrder(CommitmentState state) {
        return switch (state) {
            case OPEN -> 0;
            case ACKNOWLEDGED -> 1;
            default -> -1;
        };
    }
}
