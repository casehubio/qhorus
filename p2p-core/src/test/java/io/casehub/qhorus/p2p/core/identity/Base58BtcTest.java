package io.casehub.qhorus.p2p.core.identity;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Base58BtcTest {

    @Test
    void encode_known_value() {
        byte[] input = {0, 0, 1, 2, 3};
        String encoded = Base58Btc.encode(input);
        byte[] decoded = Base58Btc.decode(encoded);
        assertArrayEquals(input, decoded);
    }

    @Test
    void encode_empty_input() {
        assertEquals("", Base58Btc.encode(new byte[0]));
        assertArrayEquals(new byte[0], Base58Btc.decode(""));
    }

    @Test
    void decode_invalid_character_throws() {
        assertThrows(IllegalArgumentException.class, () -> Base58Btc.decode("0OIl"));
    }

    @Property
    void roundtrip_preserves_bytes(@ForAll @Size(min = 1, max = 64) byte[] input) {
        String encoded = Base58Btc.encode(input);
        byte[] decoded = Base58Btc.decode(encoded);
        assertArrayEquals(input, decoded);
    }

    @Test
    void leading_zeros_preserved() {
        byte[] input = {0, 0, 0, 1};
        String encoded = Base58Btc.encode(input);
        assertTrue(encoded.startsWith("111"), "Leading zeros should map to '1's");
        byte[] decoded = Base58Btc.decode(encoded);
        assertArrayEquals(input, decoded);
    }
}
