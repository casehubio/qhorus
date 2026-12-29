package io.casehub.qhorus.p2p.core.peer;

import java.time.Instant;

public record LifecycleState(PeerState peerState, Instant departureStarted) {}
