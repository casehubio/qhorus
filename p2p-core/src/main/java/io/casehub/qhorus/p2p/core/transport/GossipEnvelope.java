package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.serde.P2PSerialization;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public record GossipEnvelope(String channelId, EventLogEntry entry) {

    private static final byte VERSION = 0x01;

    public byte[] serialize() {
        try (var bos = new ByteArrayOutputStream(); var oos = new ObjectOutputStream(bos)) {
            oos.writeByte(VERSION);
            byte[] channelBytes = channelId.getBytes(StandardCharsets.UTF_8);
            oos.writeShort(channelBytes.length);
            oos.write(channelBytes);
            writeEntry(oos, entry);
            oos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static GossipEnvelope deserialize(byte[] data) {
        try (var bis = new ByteArrayInputStream(data); var ois = new ObjectInputStream(bis)) {
            byte version = ois.readByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("Unknown GossipEnvelope version: " + version);
            }
            int channelLen = ois.readUnsignedShort();
            byte[] channelBytes = ois.readNBytes(channelLen);
            String channelId = new String(channelBytes, StandardCharsets.UTF_8);
            EventLogEntry entry = readEntry(ois);
            return new GossipEnvelope(channelId, entry);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeEntry(ObjectOutputStream oos, EventLogEntry entry) throws IOException {
        oos.write(entry.hash().bytes());
        oos.write(entry.previousHash().bytes());
        oos.writeInt(entry.signature().length);
        oos.write(entry.signature());
        P2PSerialization.writeVectorClock(oos, entry.vectorClock());
        oos.writeUTF(entry.agentDid());
        oos.writeLong(entry.timestamp().physicalMs());
        oos.writeInt(entry.timestamp().logicalCounter());
        oos.writeUTF(entry.domain().name());
        oos.writeUTF(entry.eventType());
        byte[] payload = entry.payload().getBytes(StandardCharsets.UTF_8);
        oos.writeInt(payload.length);
        oos.write(payload);
    }

    private static EventLogEntry readEntry(ObjectInputStream ois) throws IOException {
        MerkleHash hash = new MerkleHash(ois.readNBytes(32));
        MerkleHash previousHash = new MerkleHash(ois.readNBytes(32));
        int sigLen = ois.readInt();
        byte[] signature = ois.readNBytes(sigLen);
        var vectorClock = P2PSerialization.readVectorClock(ois);
        String agentDid = ois.readUTF();
        long physicalMs = ois.readLong();
        int logicalCounter = ois.readInt();
        var timestamp = HybridLogicalClock.of(physicalMs, logicalCounter);
        var domain = EventDomain.valueOf(ois.readUTF());
        String eventType = ois.readUTF();
        int payloadLen = ois.readInt();
        String payload = new String(ois.readNBytes(payloadLen), StandardCharsets.UTF_8);
        return new EventLogEntry(hash, previousHash, signature, vectorClock, agentDid, timestamp, domain, eventType, payload);
    }
}
