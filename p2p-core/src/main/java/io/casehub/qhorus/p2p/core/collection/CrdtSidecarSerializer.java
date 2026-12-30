package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.LwwRegister;
import io.casehub.qhorus.p2p.core.crdt.OrSet;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class CrdtSidecarSerializer {

    private CrdtSidecarSerializer() {}

    public static <T> byte[] serializeLww(LwwRegister<T> register) {
        try (var bos = new ByteArrayOutputStream(); var dos = new DataOutputStream(bos)) {
            byte[] valueBytes = register.value().toString().getBytes(StandardCharsets.UTF_8);
            dos.writeInt(valueBytes.length);
            dos.write(valueBytes);
            dos.writeLong(register.timestamp().physicalMs());
            dos.writeInt(register.timestamp().logicalCounter());
            dos.writeUTF(register.agentDid());
            dos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> LwwRegister<T> deserializeLww(byte[] bytes) {
        try (var dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int len = dis.readInt();
            String value = new String(dis.readNBytes(len), StandardCharsets.UTF_8);
            long physMs = dis.readLong();
            int logCtr = dis.readInt();
            String agentDid = dis.readUTF();
            return (LwwRegister<T>) new LwwRegister<>(value, HybridLogicalClock.of(physMs, logCtr), agentDid);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static <E> byte[] serializeGSet(GSet<E> set) {
        try (var bos = new ByteArrayOutputStream(); var dos = new DataOutputStream(bos)) {
            var sorted = set.elements().stream().map(Object::toString).sorted().toList();
            dos.writeInt(sorted.size());
            for (String elem : sorted) {
                dos.writeUTF(elem);
            }
            dos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <E> GSet<E> deserializeGSet(byte[] bytes) {
        try (var dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int size = dis.readInt();
            var elements = new LinkedHashSet<E>();
            for (int i = 0; i < size; i++) {
                elements.add((E) dis.readUTF());
            }
            return new GSet<>(elements);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static <E> byte[] serializeOrSet(OrSet<E> set) {
        try (var bos = new ByteArrayOutputStream(); var dos = new DataOutputStream(bos)) {
            var sortedKeys = set.elements().entrySet().stream()
                    .sorted(Comparator.comparing(e -> e.getKey().toString()))
                    .toList();
            dos.writeInt(sortedKeys.size());
            for (var entry : sortedKeys) {
                dos.writeUTF(entry.getKey().toString());
                var sortedTags = entry.getValue().stream().sorted().toList();
                dos.writeInt(sortedTags.size());
                for (String tag : sortedTags) {
                    dos.writeUTF(tag);
                }
            }
            dos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <E> OrSet<E> deserializeOrSet(byte[] bytes) {
        try (var dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int keyCount = dis.readInt();
            var elements = new LinkedHashMap<E, Set<String>>();
            for (int i = 0; i < keyCount; i++) {
                E key = (E) dis.readUTF();
                int tagCount = dis.readInt();
                var tags = new LinkedHashSet<String>();
                for (int j = 0; j < tagCount; j++) {
                    tags.add(dis.readUTF());
                }
                elements.put(key, tags);
            }
            return new OrSet<>(elements);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
