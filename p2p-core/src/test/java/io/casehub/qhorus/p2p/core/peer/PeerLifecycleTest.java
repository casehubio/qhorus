package io.casehub.qhorus.p2p.core.peer;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PeerLifecycleTest {

    @Test
    void offline_to_joining_on_discovery() {
        var lifecycle = new PeerLifecycle("peer-1", DeparturePolicy.defaults());
        assertEquals(PeerState.OFFLINE, lifecycle.state());
        lifecycle.onDiscovered();
        assertEquals(PeerState.JOINING, lifecycle.state());
    }

    @Test
    void joining_to_active_after_sync() {
        var lifecycle = new PeerLifecycle("peer-1", DeparturePolicy.defaults());
        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();
        assertEquals(PeerState.ACTIVE, lifecycle.state());
    }

    @Test
    void active_to_departing_on_graceful_shutdown() {
        var lifecycle = activePeer();
        lifecycle.onGracefulShutdown();
        assertEquals(PeerState.DEPARTING, lifecycle.state());
    }

    @Test
    void departing_to_active_on_reconnect_within_grace_period() {
        var lifecycle = activePeer();
        lifecycle.onGracefulShutdown();
        assertEquals(PeerState.DEPARTING, lifecycle.state());
        lifecycle.onReconnect();
        assertEquals(PeerState.ACTIVE, lifecycle.state());
    }

    @Test
    void departing_to_offline_after_commitment_transfer() {
        var lifecycle = activePeer();
        lifecycle.onGracefulShutdown();
        lifecycle.onCommitmentsTransferred();
        assertEquals(PeerState.OFFLINE, lifecycle.state());
    }

    @Test
    void heartbeat_timeout_triggers_obligation_fan_out() {
        var lifecycle = activePeer();
        List<PeerLifecycle.PeerLifecycleEvent> events = new ArrayList<>();
        lifecycle.addListener(events::add);
        lifecycle.onHeartbeatTimeout();
        assertEquals(PeerState.DEPARTING, lifecycle.state());
        assertEquals(1, events.size());
        assertEquals(PeerLifecycle.PeerLifecycleEvent.OBLIGATION_FAN_OUT, events.get(0));
    }

    @Test
    void departing_does_not_reconnect_after_grace_period_expires() {
        var lifecycle = new PeerLifecycle("peer-1", new DeparturePolicy(Duration.ZERO, true));
        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();
        lifecycle.onGracefulShutdown();
        lifecycle.onReconnect();
        assertEquals(PeerState.DEPARTING, lifecycle.state());
    }

    private static PeerLifecycle activePeer() {
        var lifecycle = new PeerLifecycle("peer-1", DeparturePolicy.defaults());
        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();
        return lifecycle;
    }
}
