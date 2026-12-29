package io.casehub.qhorus.p2p.core.crdt;

import net.jqwik.api.*;

import static org.junit.jupiter.api.Assertions.*;

class OrSetPropertyTest {

    @Property
    void merge_preserves_all_additions(
            @ForAll("elements") String e1,
            @ForAll("elements") String e2) {
        var a = OrSet.<String>empty().add(e1);
        var b = OrSet.<String>empty().add(e2);
        var merged = a.merge(b);
        assertTrue(merged.contains(e1));
        assertTrue(merged.contains(e2));
    }

    @Property
    void merge_is_idempotent(
            @ForAll("orsets") OrSet<String> a) {
        assertEquals(a.lookup(), a.merge(a).lookup());
    }

    @Property
    void add_then_remove_then_concurrent_add_survives() {
        var nodeA = OrSet.<String>empty().add("x");
        var nodeB = nodeA.remove("x");
        var nodeC = OrSet.<String>empty().add("x");
        var merged = nodeB.merge(nodeC);
        assertTrue(merged.contains("x"), "Concurrent add should survive a remove");
    }

    @Property
    void remove_only_affects_observed_tags() {
        var base = OrSet.<String>empty().add("x");
        var withRemove = base.remove("x");
        assertFalse(withRemove.contains("x"));

        var concurrentAdd = OrSet.<String>empty().add("x");
        var merged = withRemove.merge(concurrentAdd);
        assertTrue(merged.contains("x"), "Unobserved tag survives remove");
    }

    @Provide
    Arbitrary<OrSet<String>> orsets() {
        return Arbitraries.of("a", "b", "c")
                .list().ofMaxSize(4)
                .map(list -> {
                    var set = OrSet.<String>empty();
                    for (String e : list) set = set.add(e);
                    return set;
                });
    }

    @Provide
    Arbitrary<String> elements() {
        return Arbitraries.of("x", "y", "z");
    }
}
