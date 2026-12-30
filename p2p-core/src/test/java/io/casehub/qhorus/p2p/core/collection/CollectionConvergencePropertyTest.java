package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.LwwRegister;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
import net.jqwik.api.*;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionConvergencePropertyTest {

    @Property
    void lww_merge_is_commutative(
            @ForAll("lwwRegisters") LwwRegister<String> a,
            @ForAll("lwwRegisters") LwwRegister<String> b) {
        assertThat(a.merge(b)).isEqualTo(b.merge(a));
    }

    @Property
    void lww_merge_is_idempotent(@ForAll("lwwRegisters") LwwRegister<String> a) {
        assertThat(a.merge(a)).isEqualTo(a);
    }

    @Property
    void gset_merge_is_commutative(
            @ForAll("gsets") GSet<String> a,
            @ForAll("gsets") GSet<String> b) {
        assertThat(a.merge(b).elements()).isEqualTo(b.merge(a).elements());
    }

    @Property
    void orset_merge_preserves_all_tags(
            @ForAll("orsets") OrSet<String> a,
            @ForAll("orsets") OrSet<String> b) {
        var merged = a.merge(b);
        for (var entry : a.elements().entrySet()) {
            if (merged.elements().containsKey(entry.getKey())) {
                assertThat(merged.elements().get(entry.getKey()))
                        .containsAll(entry.getValue());
            }
        }
    }

    @Provide
    Arbitrary<LwwRegister<String>> lwwRegisters() {
        return Combinators.combine(
                Arbitraries.of("val-1", "val-2", "val-3"),
                Arbitraries.longs().between(1, 10000),
                Arbitraries.integers().between(0, 100),
                Arbitraries.of("agent-A", "agent-B", "agent-C")
        ).as((v, ms, ctr, did) -> new LwwRegister<>(v, HybridLogicalClock.of(ms, ctr), did));
    }

    @Provide
    Arbitrary<GSet<String>> gsets() {
        return Arbitraries.of("alpha", "beta", "gamma", "delta")
                .set().ofMinSize(0).ofMaxSize(4)
                .map(GSet::new);
    }

    @Provide
    Arbitrary<OrSet<String>> orsets() {
        var tagSet = Arbitraries.of("u1", "u2", "u3").set().ofMinSize(1).ofMaxSize(3);
        return Combinators.combine(
                Arbitraries.of("alpha", "beta").set().ofMinSize(0).ofMaxSize(2),
                tagSet
        ).as((keys, tags) -> {
            var elements = new java.util.HashMap<String, Set<String>>();
            for (String key : keys) {
                elements.put(key, tags);
            }
            return new OrSet<>(Map.copyOf(elements));
        });
    }
}
