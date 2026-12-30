package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.*;

public class MerkleTree<T extends Hashable> {

    private final List<T> entries;
    private final MerkleHash root;
    private final Map<MerkleHash, T> hashIndex;

    private MerkleTree(List<T> entries, MerkleHash root, Map<MerkleHash, T> hashIndex) {
        this.entries = entries;
        this.root = root;
        this.hashIndex = hashIndex;
    }

    public static <T extends Hashable> MerkleTree<T> of(List<T> entries) {
        if (entries.isEmpty()) {
            return new MerkleTree<>(List.of(), MerkleHash.genesis(), Map.of());
        }

        var hashIndex = new LinkedHashMap<MerkleHash, T>();
        for (T entry : entries) {
            hashIndex.put(entry.hash(), entry);
        }

        MerkleHash root = computeRoot(entries);
        return new MerkleTree<>(List.copyOf(entries), root, Map.copyOf(hashIndex));
    }

    public MerkleHash root() {
        return root;
    }

    public List<T> entries() {
        return entries;
    }

    public int size() {
        return entries.size();
    }

    public boolean contains(MerkleHash hash) {
        return hashIndex.containsKey(hash);
    }

    public List<T> findMissing(MerkleTree<T> remote) {
        var missing = new ArrayList<T>();
        for (T entry : remote.entries) {
            if (!hashIndex.containsKey(entry.hash())) {
                missing.add(entry);
            }
        }
        return Collections.unmodifiableList(missing);
    }

    private static <T extends Hashable> MerkleHash computeRoot(List<T> entries) {
        if (entries.size() == 1) {
            return entries.get(0).hash();
        }
        var hashes = new ArrayList<MerkleHash>();
        for (T entry : entries) {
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
