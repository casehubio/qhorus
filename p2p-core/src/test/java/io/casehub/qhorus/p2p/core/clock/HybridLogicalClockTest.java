package io.casehub.qhorus.p2p.core.clock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HybridLogicalClockTest {

    @Test
    void send_advances_past_local_physical_time() {
        var clock = HybridLogicalClock.of(100L, 0);
        var next = clock.send(105L);
        assertEquals(105L, next.physicalMs());
        assertEquals(0, next.logicalCounter());
    }

    @Test
    void send_increments_logical_when_physical_unchanged() {
        var clock = HybridLogicalClock.of(100L, 0);
        var next = clock.send(100L);
        assertEquals(100L, next.physicalMs());
        assertEquals(1, next.logicalCounter());
    }

    @Test
    void send_increments_logical_when_physical_behind() {
        var clock = HybridLogicalClock.of(100L, 3);
        var next = clock.send(99L);
        assertEquals(100L, next.physicalMs());
        assertEquals(4, next.logicalCounter());
    }

    @Test
    void receive_advances_past_both_local_and_remote() {
        var local = HybridLogicalClock.of(100L, 2);
        var remote = HybridLogicalClock.of(105L, 3);
        var result = local.receive(remote, 102L);
        assertEquals(105L, result.physicalMs());
        assertEquals(4, result.logicalCounter());
    }

    @Test
    void receive_when_local_ahead_of_remote_and_physical() {
        var local = HybridLogicalClock.of(110L, 5);
        var remote = HybridLogicalClock.of(105L, 3);
        var result = local.receive(remote, 102L);
        assertEquals(110L, result.physicalMs());
        assertEquals(6, result.logicalCounter());
    }

    @Test
    void receive_when_physical_ahead_of_both() {
        var local = HybridLogicalClock.of(100L, 2);
        var remote = HybridLogicalClock.of(105L, 3);
        var result = local.receive(remote, 110L);
        assertEquals(110L, result.physicalMs());
        assertEquals(0, result.logicalCounter());
    }

    @Test
    void compareTo_orders_by_physical_then_logical() {
        var a = HybridLogicalClock.of(100L, 5);
        var b = HybridLogicalClock.of(101L, 0);
        assertTrue(a.compareTo(b) < 0);

        var c = HybridLogicalClock.of(100L, 3);
        var d = HybridLogicalClock.of(100L, 7);
        assertTrue(c.compareTo(d) < 0);
    }

    @Test
    void hlc_stays_within_ntp_error_bounds() {
        long now = System.currentTimeMillis();
        var clock = HybridLogicalClock.of(now, 0);
        var next = clock.send(now);
        long drift = Math.abs(next.physicalMs() - now);
        assertTrue(drift <= 1, "Physical time should not drift beyond NTP error");
    }
}
