package io.casehub.qhorus.p2p.core.merkle;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class MerkleHashTest {

    @Test
    void hash_of_same_input_is_deterministic() {
        byte[] data = "hello world".getBytes(StandardCharsets.UTF_8);
        var a = MerkleHash.of(data);
        var b = MerkleHash.of(data);
        assertEquals(a, b);
    }

    @Test
    void hash_of_different_input_differs() {
        var a = MerkleHash.of("hello".getBytes(StandardCharsets.UTF_8));
        var b = MerkleHash.of("world".getBytes(StandardCharsets.UTF_8));
        assertNotEquals(a, b);
    }

    @Test
    void hash_is_32_bytes_sha256() {
        var hash = MerkleHash.of("test".getBytes(StandardCharsets.UTF_8));
        assertEquals(32, hash.bytes().length);
    }

    @Test
    void hash_of_multiple_fields_concatenates_then_hashes() {
        byte[] a = "field1".getBytes(StandardCharsets.UTF_8);
        byte[] b = "field2".getBytes(StandardCharsets.UTF_8);
        var combined = MerkleHash.of(a, b);
        var separate1 = MerkleHash.of(a);
        var separate2 = MerkleHash.of(b);
        assertNotEquals(combined, separate1);
        assertNotEquals(combined, separate2);
    }

    @Test
    void genesis_hash_is_all_zeros() {
        var genesis = MerkleHash.genesis();
        for (byte b : genesis.bytes()) {
            assertEquals(0, b);
        }
    }

    @Test
    void hex_representation_is_lowercase_64_chars() {
        var hash = MerkleHash.of("test".getBytes(StandardCharsets.UTF_8));
        String hex = hash.toHex();
        assertEquals(64, hex.length());
        assertTrue(hex.matches("[0-9a-f]+"));
    }
}
