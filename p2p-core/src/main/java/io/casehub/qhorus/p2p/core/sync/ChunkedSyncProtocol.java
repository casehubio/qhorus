package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.*;
import java.util.stream.Collectors;

public class ChunkedSyncProtocol {

    public SyncRequest createRequest(String localDid, MerkleTree localTree) {
        Set<MerkleHash> knownHashes = localTree.entries().stream()
                .map(EventLogEntry::hash)
                .collect(Collectors.toUnmodifiableSet());
        return new SyncRequest(localDid, localTree.root(), knownHashes);
    }

    public SyncResponse handleRequest(String localDid, MerkleTree localTree, SyncRequest request) {
        if (localTree.root().equals(request.localRoot())) {
            return new SyncResponse(localDid, localTree.root(), List.of());
        }
        var missing = new ArrayList<EventLogEntry>();
        for (EventLogEntry entry : localTree.entries()) {
            if (!request.knownHashes().contains(entry.hash())) {
                missing.add(entry);
            }
        }
        return new SyncResponse(localDid, localTree.root(), missing);
    }
}
