package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChunkedSyncProtocolTest {

    private ChunkedSyncProtocol<EventLogEntry> protocol;
    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private PeerIdentity agentB;

    @BeforeEach
    void setUp() {
        protocol = new ChunkedSyncProtocol<>();
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        agentB = identityProvider.generate();
    }

    @Test
    void identical_trees_produce_empty_response() {
        var shared = createEntry(agentA, 1L, "shared");
        var localTree = MerkleTree.of(List.of(shared));
        var remoteTree = MerkleTree.of(List.of(shared));

        var request = protocol.createRequest(agentA.did(), localTree);
        var response = protocol.handleRequest(agentB.did(), remoteTree, request);
        assertTrue(response.missingEntries().isEmpty());
    }

    @Test
    void fetches_only_missing_entries() {
        var shared = createEntry(agentA, 1L, "shared");
        var extra = createEntry(agentB, 2L, "extra");
        var localTree = MerkleTree.of(List.of(shared));
        var remoteTree = MerkleTree.of(List.of(shared, extra));

        var request = protocol.createRequest(agentA.did(), localTree);
        var response = protocol.handleRequest(agentB.did(), remoteTree, request);
        assertEquals(1, response.missingEntries().size());
        assertEquals("extra", response.missingEntries().get(0).payload());
    }

    @Test
    void request_contains_all_known_hashes() {
        var e1 = createEntry(agentA, 1L, "first");
        var e2 = createEntry(agentA, 2L, "second");
        var tree = MerkleTree.of(List.of(e1, e2));

        var request = protocol.createRequest(agentA.did(), tree);
        assertEquals(2, request.knownHashes().size());
        assertTrue(request.knownHashes().contains(e1.hash()));
        assertTrue(request.knownHashes().contains(e2.hash()));
    }

    private EventLogEntry createEntry(PeerIdentity agent, long seq, String payload) {
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload,
                agent.keyPair().getPrivate()
        );
    }
}
