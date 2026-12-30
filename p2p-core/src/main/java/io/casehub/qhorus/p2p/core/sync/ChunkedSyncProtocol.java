package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.*;
import java.util.stream.Collectors;

public class ChunkedSyncProtocol<T extends Hashable> {

    public SyncRequest createRequest(String localDid, MerkleTree<T> localTree) {
        Set<MerkleHash> knownHashes = localTree.entries().stream()
                .map(Hashable::hash)
                .collect(Collectors.toUnmodifiableSet());
        return new SyncRequest(localDid, localTree.root(), knownHashes);
    }

    public SyncResponse<T> handleRequest(String localDid, MerkleTree<T> localTree, SyncRequest request) {
        if (localTree.root().equals(request.localRoot())) {
            return new SyncResponse<>(localDid, localTree.root(), List.of());
        }
        var missing = new ArrayList<T>();
        for (T entry : localTree.entries()) {
            if (!request.knownHashes().contains(entry.hash())) {
                missing.add(entry);
            }
        }
        return new SyncResponse<>(localDid, localTree.root(), missing);
    }
}
