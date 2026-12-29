package io.casehub.qhorus.p2p.core.serde;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class P2PSerializationTest {

    @Test
    void vectorClock_roundtrip_preserves_all_entries() {
        var clock = VectorClock.of(Map.of("did:key:abc", 42L, "did:key:def", 17L));
        byte[] bytes = P2PSerialization.serializeVectorClock(clock);
        VectorClock restored = P2PSerialization.deserializeVectorClock(bytes);
        assertEquals(clock, restored);
    }

    @Test
    void vectorClock_empty_roundtrip() {
        var clock = VectorClock.of(Map.of());
        byte[] bytes = P2PSerialization.serializeVectorClock(clock);
        VectorClock restored = P2PSerialization.deserializeVectorClock(bytes);
        assertEquals(clock, restored);
    }

    @Test
    void hlc_roundtrip_preserves_values() {
        var hlc = HybridLogicalClock.of(1703865600000L, 42);
        byte[] bytes = P2PSerialization.serializeHlc(hlc);
        HybridLogicalClock restored = P2PSerialization.deserializeHlc(bytes);
        assertEquals(hlc, restored);
    }

    @Test
    void vectorClock_serialization_is_deterministic() {
        var clock = VectorClock.of(Map.of("z-agent", 1L, "a-agent", 2L, "m-agent", 3L));
        byte[] first = P2PSerialization.serializeVectorClock(clock);
        byte[] second = P2PSerialization.serializeVectorClock(clock);
        assertArrayEquals(first, second);
    }
}
