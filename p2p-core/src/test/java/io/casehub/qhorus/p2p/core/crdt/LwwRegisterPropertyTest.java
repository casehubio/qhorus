package io.casehub.qhorus.p2p.core.crdt;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import net.jqwik.api.*;

import static org.junit.jupiter.api.Assertions.*;

class LwwRegisterPropertyTest {

    @Property
    void merge_is_commutative(
            @ForAll("registers") LwwRegister<String> a,
            @ForAll("registers") LwwRegister<String> b) {
        assertEquals(a.merge(b), b.merge(a));
    }

    @Property
    void merge_is_idempotent(
            @ForAll("registers") LwwRegister<String> a) {
        assertEquals(a.merge(a), a);
    }

    @Property
    void later_timestamp_wins(
            @ForAll("values") String v1,
            @ForAll("values") String v2) {
        var early = new LwwRegister<>(v1, HybridLogicalClock.of(100L, 0), "agent-A");
        var late = new LwwRegister<>(v2, HybridLogicalClock.of(200L, 0), "agent-B");
        var merged = early.merge(late);
        assertEquals(v2, merged.value());
    }

    @Property
    void tie_breaks_on_agent_did(
            @ForAll("values") String v1,
            @ForAll("values") String v2) {
        var a = new LwwRegister<>(v1, HybridLogicalClock.of(100L, 0), "agent-A");
        var b = new LwwRegister<>(v2, HybridLogicalClock.of(100L, 0), "agent-B");
        var merged = a.merge(b);
        assertEquals(merged, b.merge(a));
    }

    @Provide
    Arbitrary<LwwRegister<String>> registers() {
        return Combinators.combine(
                Arbitraries.of("val-1", "val-2", "val-3"),
                Arbitraries.longs().between(1, 1000),
                Arbitraries.integers().between(0, 10),
                Arbitraries.of("agent-A", "agent-B", "agent-C")
        ).as((v, ms, lc, did) -> new LwwRegister<>(v, HybridLogicalClock.of(ms, lc), did));
    }

    @Provide
    Arbitrary<String> values() {
        return Arbitraries.of("val-1", "val-2", "val-3");
    }
}
