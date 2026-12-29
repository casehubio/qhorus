package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.util.List;

public record SyncResponse(String senderDid, MerkleHash localRoot, List<EventLogEntry> missingEntries) {

    public SyncResponse {
        missingEntries = List.copyOf(missingEntries);
    }
}
