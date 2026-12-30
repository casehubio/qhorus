package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.LwwRegister;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
import net.jqwik.api.*;

import static org.assertj.core.api.Assertions.assertThat;

class ReplicatedCollectionImplMergePropertyTest {

    @Property
    void lww_merge_is_commutative(
            @ForAll("lwwRegisters") LwwRegister<String> a,
            @ForAll("lwwRegisters") LwwRegister<String> b) {
        assertThat(a.merge(b)).isEqualTo(b.merge(a));
    }

    @Property
    void lww_merge_is_idempotent(
            @ForAll("lwwRegisters") LwwRegister<String> a) {
        assertThat(a.merge(a)).isEqualTo(a);
    }

    @Property
    void gset_merge_is_commutative(
            @ForAll("gSets") GSet<String> a,
            @ForAll("gSets") GSet<String> b) {
        assertThat(a.merge(b).elements()).isEqualTo(b.merge(a).elements());
    }

    @Property
    void gset_merge_is_idempotent(
            @ForAll("gSets") GSet<String> a) {
        assertThat(a.merge(a).elements()).isEqualTo(a.elements());
    }

    @Property
    void orset_merge_is_commutative(
            @ForAll("orSets") OrSet<String> a,
            @ForAll("orSets") OrSet<String> b) {
        assertThat(a.merge(b).lookup()).isEqualTo(b.merge(a).lookup());
    }

    @Property
    void orset_merge_is_idempotent(
            @ForAll("orSets") OrSet<String> a) {
        assertThat(a.merge(a).lookup()).isEqualTo(a.lookup());
    }

    @Provide
    Arbitrary<LwwRegister<String>> lwwRegisters() {
        return Combinators.combine(
                Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(10),
                Arbitraries.longs().between(0, 100000),
                Arbitraries.integers().between(0, 100),
                Arbitraries.strings().alpha().ofMinLength(5).ofMaxLength(10)
        ).as((val, physMs, logCtr, did) ->
                new LwwRegister<>(val, HybridLogicalClock.of(physMs, logCtr), did));
    }

    @Provide
    Arbitrary<GSet<String>> gSets() {
        return Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(5)
                .set().ofMinSize(0).ofMaxSize(5)
                .map(GSet::new);
    }

    @Provide
    Arbitrary<OrSet<String>> orSets() {
        return Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(5)
                .set().ofMinSize(0).ofMaxSize(5)
                .map(elements -> {
                    OrSet<String> set = OrSet.empty();
                    for (String e : elements) set = set.add(e);
                    return set;
                });
    }
}
