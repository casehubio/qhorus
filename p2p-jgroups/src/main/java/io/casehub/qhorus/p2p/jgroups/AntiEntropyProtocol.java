package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.sync.ChunkedSyncProtocol;
import io.casehub.qhorus.p2p.core.sync.MerkleTree;
import io.casehub.qhorus.p2p.core.sync.SyncRequest;
import io.casehub.qhorus.p2p.core.sync.SyncResponse;

import java.util.List;

public class AntiEntropyProtocol {

    private final EventLog eventLog;
    private final ChunkedSyncProtocol syncProtocol;
    private final String localDid;

    public AntiEntropyProtocol(EventLog eventLog, String localDid) {
        this.eventLog = eventLog;
        this.syncProtocol = new ChunkedSyncProtocol();
        this.localDid = localDid;
    }

    public SyncRequest createSyncRequest() {
        MerkleTree localTree = MerkleTree.of(eventLog.causalOrder());
        return syncProtocol.createRequest(localDid, localTree);
    }

    public SyncResponse handleSyncRequest(SyncRequest request) {
        MerkleTree localTree = MerkleTree.of(eventLog.causalOrder());
        return syncProtocol.handleRequest(localDid, localTree, request);
    }

    public int applySyncResponse(SyncResponse response) {
        int applied = 0;
        for (EventLogEntry entry : response.missingEntries()) {
            try {
                eventLog.append(entry);
                applied++;
            } catch (IllegalArgumentException e) {
                // rejected — invalid signature, broken chain, or duplicate
            }
        }
        return applied;
    }

    public boolean needsSync(SyncRequest remoteRequest) {
        MerkleTree localTree = MerkleTree.of(eventLog.causalOrder());
        return !localTree.root().equals(remoteRequest.localRoot());
    }
}
