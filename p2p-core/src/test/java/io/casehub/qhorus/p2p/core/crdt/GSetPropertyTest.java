package io.casehub.qhorus.p2p.core.crdt;

import net.jqwik.api.*;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GSetPropertyTest {

    @Property
    void merge_is_commutative(
            @ForAll("gsets") GSet<String> a,
            @ForAll("gsets") GSet<String> b) {
        assertEquals(a.merge(b), b.merge(a));
    }

    @Property
    void merge_is_associative(
            @ForAll("gsets") GSet<String> a,
            @ForAll("gsets") GSet<String> b,
            @ForAll("gsets") GSet<String> c) {
        assertEquals(a.merge(b).merge(c), a.merge(b.merge(c)));
    }

    @Property
    void merge_is_idempotent(
            @ForAll("gsets") GSet<String> a) {
        assertEquals(a.merge(a), a);
    }

    @Property
    void add_is_monotonic(
            @ForAll("gsets") GSet<String> a,
            @ForAll("elements") String elem) {
        var withElem = a.add(elem);
        assertTrue(withElem.contains(elem));
        assertTrue(withElem.size() >= a.size());
    }

    @Provide
    Arbitrary<GSet<String>> gsets() {
        return Arbitraries.of("x", "y", "z", "w")
                .set().ofMaxSize(4)
                .map(GSet::new);
    }

    @Provide
    Arbitrary<String> elements() {
        return Arbitraries.of("x", "y", "z", "w", "v");
    }
}
