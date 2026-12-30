package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.api.collection.CollectionEvent;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public record CollectionChange(
        String collectionName,
        String key,
        byte[] value,
        ChangeType changeType,
        HybridLogicalClock hlc,
        String agentDid,
        byte[] contentHash,
        byte[] signature
) implements CollectionEvent {

    public static byte[] computeContentHash(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public byte[] signedPayload() {
        try (var bos = new ByteArrayOutputStream(); var dos = new DataOutputStream(bos)) {
            dos.writeUTF(collectionName);
            dos.writeUTF(key);
            dos.writeInt(value.length);
            dos.write(value);
            dos.writeUTF(changeType.name());
            dos.writeLong(hlc.physicalMs());
            dos.writeInt(hlc.logicalCounter());
            dos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
