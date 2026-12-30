package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.LwwRegister;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CrdtSidecarSerializerTest {

    @Test
    void lww_sidecar_roundtrip() {
        var register = new LwwRegister<>("value", HybridLogicalClock.of(1000L, 1), "agent-A");
        byte[] bytes = CrdtSidecarSerializer.serializeLww(register);
        LwwRegister<String> restored = CrdtSidecarSerializer.deserializeLww(bytes);
        assertThat(restored).isEqualTo(register);
    }

    @Test
    void gset_sidecar_roundtrip() {
        var set = new GSet<>(Set.of("alpha", "beta", "gamma"));
        byte[] bytes = CrdtSidecarSerializer.serializeGSet(set);
        GSet<String> restored = CrdtSidecarSerializer.deserializeGSet(bytes);
        assertThat(restored.elements()).containsExactlyInAnyOrderElementsOf(set.elements());
    }

    @Test
    void orset_sidecar_roundtrip() {
        var set = new OrSet<>(Map.of("alpha", Set.of("uuid-1", "uuid-2"), "beta", Set.of("uuid-3")));
        byte[] bytes = CrdtSidecarSerializer.serializeOrSet(set);
        OrSet<String> restored = CrdtSidecarSerializer.deserializeOrSet(bytes);
        assertThat(restored.elements()).isEqualTo(set.elements());
    }

    @Test
    void canonical_serialization_is_deterministic() {
        var set1 = new GSet<>(Set.of("gamma", "alpha", "beta"));
        var set2 = new GSet<>(Set.of("beta", "gamma", "alpha"));
        assertThat(CrdtSidecarSerializer.serializeGSet(set1))
                .isEqualTo(CrdtSidecarSerializer.serializeGSet(set2));
    }

    @Test
    void orset_canonical_serialization_is_deterministic() {
        var set1 = new OrSet<>(Map.of("b", Set.of("u2", "u1"), "a", Set.of("u3")));
        var set2 = new OrSet<>(Map.of("a", Set.of("u3"), "b", Set.of("u1", "u2")));
        assertThat(CrdtSidecarSerializer.serializeOrSet(set1))
                .isEqualTo(CrdtSidecarSerializer.serializeOrSet(set2));
    }
}
