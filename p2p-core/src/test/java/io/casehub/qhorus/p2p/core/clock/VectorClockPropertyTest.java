package io.casehub.qhorus.p2p.core.clock;

import net.jqwik.api.*;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorClockPropertyTest {

    @Property
    void merge_is_commutative(
            @ForAll("vectorClocks") VectorClock a,
            @ForAll("vectorClocks") VectorClock b) {
        assertEquals(a.merge(b), b.merge(a));
    }

    @Property
    void merge_is_associative(
            @ForAll("vectorClocks") VectorClock a,
            @ForAll("vectorClocks") VectorClock b,
            @ForAll("vectorClocks") VectorClock c) {
        assertEquals(a.merge(b).merge(c), a.merge(b.merge(c)));
    }

    @Property
    void merge_is_idempotent(
            @ForAll("vectorClocks") VectorClock a) {
        assertEquals(a.merge(a), a);
    }

    @Property
    void increment_then_merge_preserves_causality(
            @ForAll("vectorClocks") VectorClock base) {
        var advanced = base.increment("X");
        assertTrue(base.happensBefore(advanced));
        var merged = base.merge(advanced);
        assertEquals(merged, advanced);
    }

    @Provide
    Arbitrary<VectorClock> vectorClocks() {
        return Arbitraries.maps(
                Arbitraries.of("A", "B", "C"),
                Arbitraries.longs().between(0, 100)
        ).map(VectorClock::of);
    }
}
