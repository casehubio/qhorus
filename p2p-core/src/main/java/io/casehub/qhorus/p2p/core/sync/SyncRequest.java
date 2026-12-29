package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.Set;

public record SyncRequest(String senderDid, MerkleHash localRoot, Set<MerkleHash> knownHashes) {

    public SyncRequest {
        knownHashes = Set.copyOf(knownHashes);
    }
}
