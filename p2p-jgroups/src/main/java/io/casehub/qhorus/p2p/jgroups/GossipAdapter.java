package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public class GossipAdapter {

    private final EventLog eventLog;
    private final JGroupsTransport transport;
    private final PeerIdentityProvider identityProvider;

    public GossipAdapter(EventLog eventLog, JGroupsTransport transport, PeerIdentityProvider identityProvider) {
        this.eventLog = eventLog;
        this.transport = transport;
        this.identityProvider = identityProvider;
    }

    public void gossipEntry(EventLogEntry entry) {
        byte[] serialized = serializeEntry(entry);
        transport.broadcast(new TransportMessage("GOSSIP_ENTRY", serialized, entry.agentDid()));
    }

    public void handleIncoming(TransportMessage message) {
        if (!"GOSSIP_ENTRY".equals(message.type())) {return;}
        try {
            EventLogEntry entry = deserializeEntry(message.payload());
            eventLog.append(entry);
        } catch (Exception e) {
            // rejected — invalid data, bad signature, broken chain, or duplicate
        }
    }

    private static byte[] serializeEntry(EventLogEntry entry) {
        try (var bos = new ByteArrayOutputStream(); var oos = new ObjectOutputStream(bos)) {
            writeHash(oos, entry.hash());
            writeHash(oos, entry.previousHash());
            oos.writeInt(entry.signature().length);
            oos.write(entry.signature());
            writeVectorClock(oos, entry.vectorClock());
            oos.writeUTF(entry.agentDid());
            oos.writeLong(entry.timestamp().physicalMs());
            oos.writeInt(entry.timestamp().logicalCounter());
            oos.writeUTF(entry.domain().name());
            oos.writeUTF(entry.eventType());
            byte[] payload = entry.payload().getBytes(StandardCharsets.UTF_8);
            oos.writeInt(payload.length);
            oos.write(payload);
            oos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static EventLogEntry deserializeEntry(byte[] data) {
        try (var bis = new ByteArrayInputStream(data); var ois = new ObjectInputStream(bis)) {
            MerkleHash hash = readHash(ois);
            MerkleHash previousHash = readHash(ois);
            int sigLen = ois.readInt();
            byte[] signature = ois.readNBytes(sigLen);
            var vectorClock = readVectorClock(ois);
            String agentDid = ois.readUTF();
            long physicalMs = ois.readLong();
            int logicalCounter = ois.readInt();
            var timestamp = io.casehub.qhorus.p2p.core.clock.HybridLogicalClock.of(physicalMs, logicalCounter);
            var domain = io.casehub.qhorus.p2p.core.log.EventDomain.valueOf(ois.readUTF());
            String eventType = ois.readUTF();
            int payloadLen = ois.readInt();
            String payload = new String(ois.readNBytes(payloadLen), StandardCharsets.UTF_8);
            return new EventLogEntry(hash, previousHash, signature, vectorClock, agentDid, timestamp, domain, eventType, payload);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeHash(ObjectOutputStream oos, MerkleHash hash) throws IOException {
        oos.write(hash.bytes());
    }

    private static MerkleHash readHash(ObjectInputStream ois) throws IOException {
        return new MerkleHash(ois.readNBytes(32));
    }

    private static void writeVectorClock(ObjectOutputStream oos, io.casehub.qhorus.p2p.core.clock.VectorClock clock) throws IOException {
        var sorted = clock.entries().entrySet().stream()
                          .sorted(java.util.Map.Entry.comparingByKey())
                          .toList();
        oos.writeInt(sorted.size());
        for (var entry : sorted) {
            oos.writeUTF(entry.getKey());
            oos.writeLong(entry.getValue());
        }
    }

    private static io.casehub.qhorus.p2p.core.clock.VectorClock readVectorClock(ObjectInputStream ois) throws IOException {
        int size = ois.readInt();
        var map = new java.util.HashMap<String, Long>();
        for (int i = 0; i < size; i++) {
            map.put(ois.readUTF(), ois.readLong());
        }
        return io.casehub.qhorus.p2p.core.clock.VectorClock.of(map);
    }
}
