package io.casehub.qhorus.p2p.core.peer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public class PeerLifecycle {

    private final String peerId;
    private final DeparturePolicy departurePolicy;
    private final List<Consumer<PeerLifecycleEvent>> listeners = new ArrayList<>();
    private volatile PeerState state = PeerState.OFFLINE;
    private volatile Instant departureStarted;

    public PeerLifecycle(String peerId, DeparturePolicy departurePolicy) {
        this.peerId = peerId;
        this.departurePolicy = departurePolicy;
    }

    public PeerState state() {
        return state;
    }

    public String peerId() {
        return peerId;
    }

    public void onDiscovered() {
        if (state == PeerState.OFFLINE) {
            transition(PeerState.JOINING);
        }
    }

    public void onSyncComplete() {
        if (state == PeerState.JOINING) {
            transition(PeerState.ACTIVE);
        }
    }

    public void onGracefulShutdown() {
        if (state == PeerState.ACTIVE) {
            departureStarted = Instant.now();
            transition(PeerState.DEPARTING);
        }
    }

    public void onReconnect() {
        if (state == PeerState.DEPARTING && isWithinGracePeriod()) {
            departureStarted = null;
            transition(PeerState.ACTIVE);
        }
    }

    public void onCommitmentsTransferred() {
        if (state == PeerState.DEPARTING) {
            departureStarted = null;
            transition(PeerState.OFFLINE);
        }
    }

    public void onHeartbeatTimeout() {
        if (state == PeerState.ACTIVE) {
            departureStarted = Instant.now();
            transition(PeerState.DEPARTING);
            fireEvent(PeerLifecycleEvent.OBLIGATION_FAN_OUT);
        }
    }

    public void addListener(Consumer<PeerLifecycleEvent> listener) {
        listeners.add(listener);
    }

    private boolean isWithinGracePeriod() {
        if (departureStarted == null) return false;
        return Instant.now().isBefore(departureStarted.plus(departurePolicy.gracePeriod()));
    }

    private void transition(PeerState newState) {
        state = newState;
    }

    private void fireEvent(PeerLifecycleEvent event) {
        for (Consumer<PeerLifecycleEvent> listener : listeners) {
            listener.accept(event);
        }
    }

    public enum PeerLifecycleEvent {
        OBLIGATION_FAN_OUT
    }
}
