package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.List;

public record SyncResponse<T extends Hashable>(String senderDid, MerkleHash localRoot, List<T> missingEntries) {

    public SyncResponse {
        missingEntries = List.copyOf(missingEntries);
    }
}
