package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.sync.Hashable;

import java.nio.charset.StandardCharsets;

public record CollectionSnapshotEntry(String key, byte[] crdtState) implements Hashable {

    @Override
    public MerkleHash hash() {
        return MerkleHash.of(key.getBytes(StandardCharsets.UTF_8), crdtState);
    }
}
