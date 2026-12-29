package io.casehub.qhorus.p2p.core.merkle;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

public record MerkleHash(byte[] bytes) {

    private static final byte[] ZERO_HASH = new byte[32];

    public MerkleHash {
        if (bytes.length != 32) {
            throw new IllegalArgumentException("MerkleHash must be 32 bytes, got " + bytes.length);
        }
        bytes = bytes.clone();
    }

    public static MerkleHash genesis() {
        return new MerkleHash(ZERO_HASH.clone());
    }

    public static MerkleHash of(byte[]... fields) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] field : fields) {
                digest.update(field);
            }
            return new MerkleHash(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 not available", e);
        }
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    public String toHex() {
        return HexFormat.of().formatHex(bytes);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MerkleHash that)) return false;
        return Arrays.equals(bytes, that.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "MerkleHash[" + toHex().substring(0, 8) + "...]";
    }
}
