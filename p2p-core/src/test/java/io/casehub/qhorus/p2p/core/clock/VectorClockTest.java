package io.casehub.qhorus.p2p.core.clock;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorClockTest {

    @Test
    void merge_produces_element_wise_max() {
        var a = VectorClock.of(Map.of("A", 3L, "B", 1L));
        var b = VectorClock.of(Map.of("A", 1L, "B", 5L));
        var merged = a.merge(b);
        assertEquals(3L, merged.get("A"));
        assertEquals(5L, merged.get("B"));
    }

    @Test
    void concurrent_events_neither_dominates() {
        var a = VectorClock.of(Map.of("A", 2L, "B", 1L));
        var b = VectorClock.of(Map.of("A", 1L, "B", 2L));
        assertTrue(a.isConcurrentWith(b));
        assertFalse(a.happensBefore(b));
        assertFalse(b.happensBefore(a));
    }

    @Test
    void causal_ordering_a_happens_before_b() {
        var a = VectorClock.of(Map.of("A", 1L));
        var b = VectorClock.of(Map.of("A", 2L));
        assertTrue(a.happensBefore(b));
        assertFalse(b.happensBefore(a));
    }

    @Test
    void increment_advances_single_component() {
        var clock = VectorClock.empty().increment("A");
        assertEquals(1L, clock.get("A"));
        var next = clock.increment("A");
        assertEquals(2L, next.get("A"));
    }

    @Test
    void empty_clocks_are_concurrent_not_ordered() {
        var a = VectorClock.empty();
        var b = VectorClock.empty();
        assertFalse(a.happensBefore(b));
        assertFalse(b.happensBefore(a));
        assertFalse(a.isConcurrentWith(b));
    }

    @Test
    void merge_with_disjoint_keys() {
        var a = VectorClock.of(Map.of("A", 3L));
        var b = VectorClock.of(Map.of("B", 5L));
        var merged = a.merge(b);
        assertEquals(3L, merged.get("A"));
        assertEquals(5L, merged.get("B"));
        assertEquals(0L, merged.get("C"));
    }
}
