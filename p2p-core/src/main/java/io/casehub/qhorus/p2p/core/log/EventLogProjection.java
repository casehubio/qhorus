package io.casehub.qhorus.p2p.core.log;

public interface EventLogProjection<S> {

    S identity();

    S apply(S state, EventLogEntry entry);
}
