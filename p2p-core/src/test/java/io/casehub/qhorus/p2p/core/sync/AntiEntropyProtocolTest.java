package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AntiEntropyProtocolTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private PeerIdentity agentB;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        agentB = identityProvider.generate();
    }

    @Test
    void identical_logs_need_no_sync() {
        var logA = new EventLog(identityProvider);
        var logB = new EventLog(identityProvider);
        var entry = createEntry(agentA, 1L, "shared");
        logA.append(entry);
        logB.append(entry);

        var protocolA = new AntiEntropyProtocol(logA, agentA.did());
        var protocolB = new AntiEntropyProtocol(logB, agentB.did());

        var request = protocolA.createSyncRequest();
        assertFalse(protocolB.needsSync(request));
    }

    @Test
    void divergent_logs_detect_missing_entries() {
        var logA = new EventLog(identityProvider);
        var logB = new EventLog(identityProvider);
        var shared = createEntry(agentA, 1L, "shared");
        logA.append(shared);
        logB.append(shared);

        var extra = createEntry(agentB, 1L, "extra-on-B");
        logB.append(extra);

        var protocolA = new AntiEntropyProtocol(logA, agentA.did());
        var protocolB = new AntiEntropyProtocol(logB, agentB.did());

        var request = protocolA.createSyncRequest();
        assertTrue(protocolB.needsSync(request));

        var response = protocolB.handleSyncRequest(request);
        assertEquals(1, response.missingEntries().size());
        assertEquals("extra-on-B", response.missingEntries().get(0).payload());
    }

    @Test
    void apply_sync_response_adds_missing_entries() {
        var logA = new EventLog(identityProvider);
        var logB = new EventLog(identityProvider);
        var extra = createEntry(agentB, 1L, "only-on-B");
        logB.append(extra);

        var protocolA = new AntiEntropyProtocol(logA, agentA.did());
        var protocolB = new AntiEntropyProtocol(logB, agentB.did());

        var request = protocolA.createSyncRequest();
        var response = protocolB.handleSyncRequest(request);
        int applied = protocolA.applySyncResponse(response);

        assertEquals(1, applied);
        assertEquals(1, logA.size());
    }

    @Test
    void anti_entropy_rejects_invalid_entries() {
        var logA = new EventLog(identityProvider);
        var protocolA = new AntiEntropyProtocol(logA, agentA.did());

        var tampered = new EventLogEntry(
                MerkleHash.of("fake".getBytes()),
                MerkleHash.genesis(),
                new byte[0],
                VectorClock.of(Map.of(agentA.did(), 1L)),
                agentA.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "bad"
        );

        var response = new io.casehub.qhorus.p2p.core.sync.SyncResponse(
                agentB.did(),
                MerkleHash.genesis(),
                java.util.List.of(tampered)
        );

        int applied = protocolA.applySyncResponse(response);
        assertEquals(0, applied);
        assertEquals(0, logA.size());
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
