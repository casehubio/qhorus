package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.commitment.CommitmentProjection;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.mesh.ChannelRegistry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.sync.AntiEntropyProtocol;
import io.casehub.qhorus.p2p.core.transport.GossipAdapter;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TwoNodeMeshIntegrationTest {

    private Ed25519Identity sharedIdentity;
    private PeerIdentity agentA;
    private PeerIdentity agentB;
    private JGroupsTransport transportA;
    private JGroupsTransport transportB;
    private EventLog logA;
    private EventLog logB;

    @BeforeEach
    void setUp() throws Exception {
        sharedIdentity = new Ed25519Identity();
        agentA = sharedIdentity.generate();
        agentB = sharedIdentity.generate();

        logA = new EventLog(sharedIdentity);
        logB = new EventLog(sharedIdentity);

        transportA = JGroupsTransport.defaults();
        transportB = JGroupsTransport.defaults();

        List<TransportMessage> receivedA = new CopyOnWriteArrayList<>();
        List<TransportMessage> receivedB = new CopyOnWriteArrayList<>();

        transportA.start(new PeerInfo(agentA.did(), "localhost", 0, List.of()),
                receivedA::add);
        transportB.start(new PeerInfo(agentB.did(), "localhost", 0, List.of()),
                receivedB::add);

        Thread.sleep(1000);
    }

    @AfterEach
    void tearDown() {
        transportA.stop();
        transportB.stop();
    }

    @Test
    void channel_creation_propagates_via_anti_entropy() {
        var registryA = new ChannelRegistry(logA);
        registryA.createChannel("test-channel", ChannelSemantic.APPEND, agentA);

        var antiEntropyA = new AntiEntropyProtocol(logA, agentA.did());
        var antiEntropyB = new AntiEntropyProtocol(logB, agentB.did());

        var request = antiEntropyB.createSyncRequest();
        var response = antiEntropyA.handleSyncRequest(request);
        antiEntropyB.applySyncResponse(response);

        var registryB = new ChannelRegistry(logB);
        registryB.replayFrom(logB);

        assertTrue(registryB.findByName("test-channel").isPresent());
        assertEquals(ChannelSemantic.APPEND, registryB.findByName("test-channel").get().semantic());
    }

    @Test
    void command_dispatch_via_gossip() throws Exception {
        var channelLogsA = new java.util.concurrent.ConcurrentHashMap<>(java.util.Map.of("test-ch", logA));
        var channelLogsB = new java.util.concurrent.ConcurrentHashMap<>(java.util.Map.of("test-ch", logB));
        var gossipA = new GossipAdapter(channelLogsA, transportA, sharedIdentity);
        var gossipB = new GossipAdapter(channelLogsB, transportB, sharedIdentity);

        var latch = new CountDownLatch(1);
        transportB.stop();
        transportB = JGroupsTransport.defaults();
        transportB.start(new PeerInfo(agentB.did(), "localhost", 0, List.of()), msg -> {
            gossipB.handleIncoming(msg);
            latch.countDown();
        });
        Thread.sleep(1000);

        var command = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(agentA.did(), 1L)),
                agentA.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "do-the-thing",
                agentA.keyPair().getPrivate()
        );
        logA.append(command);
        gossipA.gossipEntry("test-ch", command);

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Node B should receive gossip");
        assertEquals(1, logB.size());
        assertEquals("do-the-thing", logB.causalOrder().get(0).payload());
    }

    @Test
    void commitment_lifecycle_across_nodes() {
        appendCommitment(logA, agentA, 1L, "commit-1", CommitmentState.OPEN);

        var antiA = new AntiEntropyProtocol(logA, agentA.did());
        var antiB = new AntiEntropyProtocol(logB, agentB.did());

        antiB.applySyncResponse(antiA.handleSyncRequest(antiB.createSyncRequest()));

        appendCommitment(logB, agentB, 1L, "commit-1", CommitmentState.ACKNOWLEDGED);
        appendCommitment(logB, agentB, 2L, "commit-1", CommitmentState.FULFILLED);

        antiA.applySyncResponse(antiB.handleSyncRequest(antiA.createSyncRequest()));

        var projectionA = logA.project(new CommitmentProjection());
        var projectionB = logB.project(new CommitmentProjection());

        assertEquals(CommitmentState.FULFILLED, projectionA.get("commit-1"));
        assertEquals(CommitmentState.FULFILLED, projectionB.get("commit-1"));
    }

    @Test
    void anti_entropy_syncs_full_history_to_new_node() {
        appendEntry(logA, agentA, 1L, "first");
        appendEntry(logA, agentA, 2L, "second");
        appendEntry(logA, agentA, 3L, "third");

        var antiA = new AntiEntropyProtocol(logA, agentA.did());
        var antiB = new AntiEntropyProtocol(logB, agentB.did());

        var request = antiB.createSyncRequest();
        assertTrue(antiA.needsSync(request));

        var response = antiA.handleSyncRequest(request);
        int applied = antiB.applySyncResponse(response);

        assertEquals(3, applied);
        assertEquals(3, logB.size());
    }

    private void appendEntry(EventLog log, PeerIdentity agent, long seq, String payload) {
        MerkleHash prevHash = lastHash(log, agent);
        var entry = EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload,
                agent.keyPair().getPrivate()
        );
        log.append(entry);
    }

    private void appendCommitment(EventLog log, PeerIdentity agent, long seq, String commitId, CommitmentState state) {
        MerkleHash prevHash = lastHash(log, agent);
        var entry = EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.COMMITMENT,
                "STATE_CHANGE",
                commitId + "|" + state.name(),
                agent.keyPair().getPrivate()
        );
        log.append(entry);
    }

    private MerkleHash lastHash(EventLog log, PeerIdentity agent) {
        var chain = log.entriesForAgent(agent.did());
        return chain.isEmpty() ? MerkleHash.genesis() : chain.get(chain.size() - 1).hash();
    }
}
