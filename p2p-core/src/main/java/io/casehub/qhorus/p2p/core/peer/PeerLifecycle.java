package io.casehub.qhorus.p2p.core.peer;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class PeerLifecycle {

    private final String peerId;
    private final DeparturePolicy departurePolicy;
    private final List<Consumer<PeerLifecycleEvent>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicReference<LifecycleState> state =
            new AtomicReference<>(new LifecycleState(PeerState.OFFLINE, null));

    public PeerLifecycle(String peerId, DeparturePolicy departurePolicy) {
        this.peerId = peerId;
        this.departurePolicy = departurePolicy;
    }

    public PeerState state() {return state.get().peerState();}

    public String peerId() {
        return peerId;
    }

    public void onDiscovered() {
        state.getAndUpdate(current ->
                                   current.peerState() == PeerState.OFFLINE
                                   ? new LifecycleState(PeerState.JOINING, null)
                                   : current);
    }

    public void onSyncComplete() {
        state.getAndUpdate(current ->
                                   current.peerState() == PeerState.JOINING
                                   ? new LifecycleState(PeerState.ACTIVE, null)
                                   : current);
    }

    public void onGracefulShutdown() {
        state.getAndUpdate(current ->
                                   current.peerState() == PeerState.ACTIVE
                                   ? new LifecycleState(PeerState.DEPARTING, Instant.now())
                                   : current);
    }

    public void onReconnect() {
        state.getAndUpdate(current -> {
            if (current.peerState() == PeerState.DEPARTING && isWithinGracePeriod(current)) {
                return new LifecycleState(PeerState.ACTIVE, null);
            }
            return current;
        });
    }

    public void onCommitmentsTransferred() {
        state.getAndUpdate(current ->
                                   current.peerState() == PeerState.DEPARTING
                                   ? new LifecycleState(PeerState.OFFLINE, null)
                                   : current);
    }

    public void onHeartbeatTimeout() {
        LifecycleState previous = state.getAndUpdate(current ->
                                                             current.peerState() == PeerState.ACTIVE
                                                             ? new LifecycleState(PeerState.DEPARTING, Instant.now())
                                                             : current);
        if (previous.peerState() == PeerState.ACTIVE) {
            fireEvent(PeerLifecycleEvent.OBLIGATION_FAN_OUT);
        }
    }

    public void addListener(Consumer<PeerLifecycleEvent> listener) {
        listeners.add(listener);
    }

    private boolean isWithinGracePeriod(LifecycleState current) {
        if (current.departureStarted() == null) return false;
        return Instant.now().isBefore(current.departureStarted().plus(departurePolicy.gracePeriod()));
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
