package io.casehub.qhorus.p2p.core.peer;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PeerLifecycleCasTest {

    private final DeparturePolicy policy = DeparturePolicy.defaults();

    @Test
    void concurrent_graceful_shutdown_results_in_exactly_one_departing_state() throws Exception {
        var lifecycle = new PeerLifecycle("peer-1", policy);
        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();
        assertEquals(PeerState.ACTIVE, lifecycle.state());

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CyclicBarrier barrier = new CyclicBarrier(threadCount);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    barrier.await(5, TimeUnit.SECONDS);
                    lifecycle.onGracefulShutdown();
                } catch (Exception e) {
                    // barrier timeout
                }
            });
        }

        executor.shutdown();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(PeerState.DEPARTING, lifecycle.state());
    }

    @Test
    void concurrent_onDiscovered_from_offline_results_in_exactly_one_joining() throws Exception {
        var lifecycle = new PeerLifecycle("peer-1", policy);
        assertEquals(PeerState.OFFLINE, lifecycle.state());

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CyclicBarrier barrier = new CyclicBarrier(threadCount);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    barrier.await(5, TimeUnit.SECONDS);
                    lifecycle.onDiscovered();
                } catch (Exception e) {
                    // barrier timeout
                }
            });
        }

        executor.shutdown();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(PeerState.JOINING, lifecycle.state());
    }

    @Test
    void listeners_receive_events_without_concurrent_modification() throws Exception {
        var lifecycle = new PeerLifecycle("peer-1", policy);
        var received = new CopyOnWriteArrayList<PeerLifecycle.PeerLifecycleEvent>();

        lifecycle.addListener(received::add);

        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CyclicBarrier barrier = new CyclicBarrier(threadCount + 1);

        // Add listeners concurrently while events fire
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    barrier.await(5, TimeUnit.SECONDS);
                    lifecycle.addListener(received::add);
                } catch (Exception e) {
                    // barrier timeout
                }
            });
        }

        barrier.await(5, TimeUnit.SECONDS);
        lifecycle.onHeartbeatTimeout();

        executor.shutdown();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));

        assertTrue(received.contains(PeerLifecycle.PeerLifecycleEvent.OBLIGATION_FAN_OUT));
    }

    @Test
    void invalid_transition_joining_to_departing_is_rejected() {
        var lifecycle = new PeerLifecycle("peer-1", policy);
        lifecycle.onDiscovered();
        assertEquals(PeerState.JOINING, lifecycle.state());

        lifecycle.onGracefulShutdown();
        assertEquals(PeerState.JOINING, lifecycle.state(), "JOINING → DEPARTING should be rejected");
    }

    @Test
    void departing_to_active_via_reconnect_within_grace_period() {
        var lifecycle = new PeerLifecycle("peer-1", policy);
        lifecycle.onDiscovered();
        lifecycle.onSyncComplete();
        lifecycle.onGracefulShutdown();
        assertEquals(PeerState.DEPARTING, lifecycle.state());

        lifecycle.onReconnect();
        assertEquals(PeerState.ACTIVE, lifecycle.state());
    }
}
