package io.casehub.qhorus.p2p.core.crdt;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PnCounterPropertyTest {

    @Property
    void merge_is_commutative(
            @ForAll("counters") PnCounter a,
            @ForAll("counters") PnCounter b) {
        assertEquals(a.merge(b).value(), b.merge(a).value());
    }

    @Property
    void merge_is_associative(
            @ForAll("counters") PnCounter a,
            @ForAll("counters") PnCounter b,
            @ForAll("counters") PnCounter c) {
        assertEquals(a.merge(b).merge(c).value(), a.merge(b.merge(c)).value());
    }

    @Property
    void merge_is_idempotent(
            @ForAll("counters") PnCounter a) {
        assertEquals(a.merge(a).value(), a.value());
    }

    @Property
    void increment_then_decrement_nets_to_zero(
            @ForAll("agents") String agent) {
        var counter = PnCounter.zero().increment(agent).decrement(agent);
        assertEquals(0L, counter.value());
    }

    @Property
    void concurrent_increments_converge(
            @ForAll("agents") String agentA,
            @ForAll("agents") String agentB) {
        net.jqwik.api.Assume.that(!agentA.equals(agentB));
        var nodeA  = PnCounter.zero().increment(agentA).increment(agentA);
        var nodeB  = PnCounter.zero().increment(agentB);
        var merged = nodeA.merge(nodeB);
        assertEquals(3L, merged.value());
    }

    @Provide
    Arbitrary<PnCounter> counters() {
        return Arbitraries.maps(
                Arbitraries.of("A", "B", "C"),
                Arbitraries.longs().between(0, 50)
        ).flatMap(inc -> Arbitraries.maps(
                Arbitraries.of("A", "B", "C"),
                Arbitraries.longs().between(0, 20)
        ).map(dec -> new PnCounter(inc, dec)));
    }

    @Provide
    Arbitrary<String> agents() {
        return Arbitraries.of("A", "B", "C");
    }
}
