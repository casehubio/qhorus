package io.casehub.qhorus.p2p.core.serde;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public final class P2PSerialization {

    private P2PSerialization() {}

    public static byte[] serializeVectorClock(VectorClock clock) {
        var entries = clock.entries().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .toList();
        int size = entries.stream().mapToInt(e -> 4 + e.getKey().getBytes(StandardCharsets.UTF_8).length + 8).sum();
        ByteBuffer buf = ByteBuffer.allocate(size);
        for (var e : entries) {
            byte[] keyBytes = e.getKey().getBytes(StandardCharsets.UTF_8);
            buf.putInt(keyBytes.length);
            buf.put(keyBytes);
            buf.putLong(e.getValue());
        }
        return buf.array();
    }

    public static VectorClock deserializeVectorClock(byte[] data) {
        ByteBuffer buf = ByteBuffer.wrap(data);
        Map<String, Long> map = new HashMap<>();
        while (buf.hasRemaining()) {
            int keyLen = buf.getInt();
            byte[] keyBytes = new byte[keyLen];
            buf.get(keyBytes);
            String key = new String(keyBytes, StandardCharsets.UTF_8);
            long value = buf.getLong();
            map.put(key, value);
        }
        return VectorClock.of(map);
    }

    public static byte[] serializeHlc(HybridLogicalClock hlc) {
        return ByteBuffer.allocate(12)
                .putLong(hlc.physicalMs())
                .putInt(hlc.logicalCounter())
                .array();
    }

    public static HybridLogicalClock deserializeHlc(byte[] data) {
        ByteBuffer buf = ByteBuffer.wrap(data);
        return HybridLogicalClock.of(buf.getLong(), buf.getInt());
    }

    public static void writeVectorClock(ObjectOutputStream oos, VectorClock clock) throws IOException {
        var sorted = clock.entries().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .toList();
        oos.writeInt(sorted.size());
        for (var entry : sorted) {
            oos.writeUTF(entry.getKey());
            oos.writeLong(entry.getValue());
        }
    }

    public static VectorClock readVectorClock(ObjectInputStream ois) throws IOException {
        int size = ois.readInt();
        Map<String, Long> map = new HashMap<>();
        for (int i = 0; i < size; i++) {
            map.put(ois.readUTF(), ois.readLong());
        }
        return VectorClock.of(map);
    }
}
