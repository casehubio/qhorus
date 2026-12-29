package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.*;

public class MerkleTree {

    private final List<EventLogEntry> entries;
    private final MerkleHash root;
    private final Map<MerkleHash, EventLogEntry> hashIndex;

    private MerkleTree(List<EventLogEntry> entries, MerkleHash root, Map<MerkleHash, EventLogEntry> hashIndex) {
        this.entries = entries;
        this.root = root;
        this.hashIndex = hashIndex;
    }

    public static MerkleTree of(List<EventLogEntry> entries) {
        if (entries.isEmpty()) {
            return new MerkleTree(List.of(), MerkleHash.genesis(), Map.of());
        }

        var hashIndex = new LinkedHashMap<MerkleHash, EventLogEntry>();
        for (EventLogEntry entry : entries) {
            hashIndex.put(entry.hash(), entry);
        }

        MerkleHash root = computeRoot(entries);
        return new MerkleTree(List.copyOf(entries), root, Map.copyOf(hashIndex));
    }

    public MerkleHash root() {
        return root;
    }

    public List<EventLogEntry> entries() {
        return entries;
    }

    public int size() {
        return entries.size();
    }

    public boolean contains(MerkleHash hash) {
        return hashIndex.containsKey(hash);
    }

    public List<EventLogEntry> findMissing(MerkleTree remote) {
        var missing = new ArrayList<EventLogEntry>();
        for (EventLogEntry entry : remote.entries) {
            if (!hashIndex.containsKey(entry.hash())) {
                missing.add(entry);
            }
        }
        return Collections.unmodifiableList(missing);
    }

    private static MerkleHash computeRoot(List<EventLogEntry> entries) {
        if (entries.size() == 1) {
            return entries.get(0).hash();
        }
        var hashes = new ArrayList<MerkleHash>();
        for (EventLogEntry entry : entries) {
            hashes.add(entry.hash());
        }
        while (hashes.size() > 1) {
            var nextLevel = new ArrayList<MerkleHash>();
            for (int i = 0; i < hashes.size(); i += 2) {
                if (i + 1 < hashes.size()) {
                    nextLevel.add(MerkleHash.of(hashes.get(i).bytes(), hashes.get(i + 1).bytes()));
                } else {
                    nextLevel.add(hashes.get(i));
                }
            }
            hashes = nextLevel;
        }
        return hashes.get(0);
    }
}
