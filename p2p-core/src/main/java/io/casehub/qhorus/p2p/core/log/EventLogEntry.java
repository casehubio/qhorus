package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.sync.Hashable;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;

public record EventLogEntry(
        MerkleHash hash,
        MerkleHash previousHash,
        byte[] signature,
        VectorClock vectorClock,
        String agentDid,
        HybridLogicalClock timestamp,
        EventDomain domain,
        String eventType,
        String payload
) implements Hashable {
    public EventLogEntry {
        signature = signature.clone();
    }

    @Override
    public byte[] signature() {
        return signature.clone();
    }


    public static EventLogEntry create(
            MerkleHash previousHash,
            VectorClock vectorClock,
            String agentDid,
            HybridLogicalClock timestamp,
            EventDomain domain,
            String eventType,
            String payload,
            PrivateKey signingKey
    ) {
        MerkleHash hash = computeHash(previousHash, vectorClock, agentDid, timestamp, domain, eventType, payload);
        byte[] signature = sign(hash.bytes(), signingKey);
        return new EventLogEntry(hash, previousHash, signature, vectorClock, agentDid, timestamp, domain, eventType, payload);
    }

    public boolean verify(PublicKey publicKey) {
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update(hash.bytes());
            return verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static MerkleHash computeHash(
            MerkleHash previousHash,
            VectorClock vectorClock,
            String agentDid,
            HybridLogicalClock timestamp,
            EventDomain domain,
            String eventType,
            String payload
    ) {
        byte[] prevBytes = previousHash.bytes();
        byte[] clockBytes = serializeVectorClock(vectorClock);
        byte[] didBytes = agentDid.getBytes(StandardCharsets.UTF_8);
        byte[] tsBytes = serializeHlc(timestamp);
        byte[] domainBytes = domain.name().getBytes(StandardCharsets.UTF_8);
        byte[] typeBytes = eventType.getBytes(StandardCharsets.UTF_8);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);

        return MerkleHash.of(prevBytes, clockBytes, didBytes, tsBytes, domainBytes, typeBytes, payloadBytes);
    }

    private static byte[] serializeVectorClock(VectorClock clock) {
        var entries = clock.entries().entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey())
                .toList();
        int size = entries.stream().mapToInt(e -> 4 + e.getKey().length() + 8).sum();
        ByteBuffer buf = ByteBuffer.allocate(size);
        for (var entry : entries) {
            byte[] keyBytes = entry.getKey().getBytes(StandardCharsets.UTF_8);
            buf.putInt(keyBytes.length);
            buf.put(keyBytes);
            buf.putLong(entry.getValue());
        }
        return buf.array();
    }

    private static byte[] serializeHlc(HybridLogicalClock hlc) {
        return ByteBuffer.allocate(12)
                .putLong(hlc.physicalMs())
                .putInt(hlc.logicalCounter())
                .array();
    }

    private static byte[] sign(byte[] data, PrivateKey key) {
        try {
            Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(key);
            signer.update(data);
            return signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Ed25519 signing failed", e);
        }
    }
}
