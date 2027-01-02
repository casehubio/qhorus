package io.casehub.qhorus.p2p.trust.federation;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum FederationStatus {
    PENDING_OWN_VOTE, OFFER_SENT, ACTIVE, REVOKING, REVOKED,
    VOTE_FAILED, DECLINED, EMERGENCY_SUSPENDED;

    private static final Map<FederationStatus, Set<FederationStatus>> VALID_TRANSITIONS = Map.of(
            PENDING_OWN_VOTE, EnumSet.of(OFFER_SENT, VOTE_FAILED),
            OFFER_SENT, EnumSet.of(ACTIVE, DECLINED),
            ACTIVE, EnumSet.of(REVOKING, EMERGENCY_SUSPENDED),
            REVOKING, EnumSet.of(REVOKED),
            REVOKED, EnumSet.noneOf(FederationStatus.class),
            VOTE_FAILED, EnumSet.noneOf(FederationStatus.class),
            DECLINED, EnumSet.noneOf(FederationStatus.class),
            EMERGENCY_SUSPENDED, EnumSet.of(REVOKING, ACTIVE)
    );

    public boolean canTransitionTo(FederationStatus target) {
        return VALID_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
