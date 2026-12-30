package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;

import java.io.*;

public record CollectionEnvelope(CollectionChange change) {

    private static final byte VERSION = 0x01;

    public byte[] serialize() {
        try (var bos = new ByteArrayOutputStream(); var dos = new DataOutputStream(bos)) {
            dos.writeByte(VERSION);
            dos.writeUTF(change.collectionName());
            dos.writeUTF(change.key());
            dos.writeInt(change.value().length);
            dos.write(change.value());
            dos.writeUTF(change.changeType().name());
            dos.writeLong(change.hlc().physicalMs());
            dos.writeInt(change.hlc().logicalCounter());
            dos.writeUTF(change.agentDid());
            dos.writeInt(change.contentHash().length);
            dos.write(change.contentHash());
            dos.writeInt(change.signature().length);
            dos.write(change.signature());
            dos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static CollectionEnvelope deserialize(byte[] data) {
        try (var dis = new DataInputStream(new ByteArrayInputStream(data))) {
            byte version = dis.readByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("Unknown CollectionEnvelope version: " + version);
            }
            String collectionName = dis.readUTF();
            String key = dis.readUTF();
            byte[] value = dis.readNBytes(dis.readInt());
            ChangeType changeType = ChangeType.valueOf(dis.readUTF());
            var hlc = HybridLogicalClock.of(dis.readLong(), dis.readInt());
            String agentDid = dis.readUTF();
            byte[] contentHash = dis.readNBytes(dis.readInt());
            byte[] signature = dis.readNBytes(dis.readInt());
            return new CollectionEnvelope(
                    new CollectionChange(collectionName, key, value, changeType, hlc, agentDid, contentHash, signature));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
