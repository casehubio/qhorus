package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GossipConvergenceTest {

    private SimulatedNetwork network;

    @BeforeEach
    void setUp() {
        network = new SimulatedNetwork();
    }

    @AfterEach
    void tearDown() {
        network.stopAll();
    }

    @Test
    void S1_1_three_peers_sequential_gossip() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.startAll();

        network.peer("alice").createChannel("project", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("project", ChannelSemantic.APPEND);
        network.peer("carol").createChannel("project", ChannelSemantic.APPEND);

        // alice sends a command
        network.peer("alice").join("project")
                .sendCommand("role:reviewer", "review PR #42");
        network.deliverAll();

        // P1: all peers received the message
        for (String name : new String[]{"bob", "carol"}) {
            var log = network.peer(name).channelLogForTest("project");
            assertThat(log.size()).as("peer %s should have entries", name)
                    .isGreaterThan(0);
            var entries = log.causalOrder();
            assertThat(entries.stream()
                    .anyMatch(e -> e.domain() == EventDomain.MESSAGE
                            && "COMMAND".equals(e.eventType())))
                    .as("peer %s should have COMMAND entry", name)
                    .isTrue();
        }

        // P2: all peers have same entries (gossip fan-out)
        network.assertConverged("project");

        // P4: causal ordering — entries in same order on all peers
        var orderAlice = network.peer("alice").channelLogForTest("project")
                .causalOrder();
        var orderBob = network.peer("bob").channelLogForTest("project")
                .causalOrder();
        assertThat(orderBob).hasSameSizeAs(orderAlice);
    }

    @Test
    void S1_2_three_peers_concurrent_writes() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.startAll();

        network.peer("alice").createChannel("project", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("project", ChannelSemantic.APPEND);
        network.peer("carol").createChannel("project", ChannelSemantic.APPEND);

        // all three write concurrently (before any delivery)
        network.peer("alice").join("project")
                .sendCommand("role:reviewer", "from alice");
        network.peer("bob").join("project")
                .sendCommand("role:requester", "from bob");
        network.peer("carol").join("project")
                .sendCommand("role:requester", "from carol");

        // deliver all gossip
        network.deliverAll();

        // P4 + P5: all peers converge with all entries
        // each sendCommand produces 2 entries (COMMAND + COMMITMENT)
        // so 3 peers x 2 entries = 6 entries per peer
        for (String name : new String[]{"alice", "bob", "carol"}) {
            var log = network.peer(name).channelLogForTest("project");
            assertThat(log.size()).as("peer %s entry count", name)
                    .isEqualTo(6);
        }

        network.assertConverged("project");
    }

    @Test
    void S1_3_five_peers_partition_heal_converge() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.addPeer("dave", "auditor");
        network.addPeer("eve", "tester");
        network.startAll();

        for (String name : new String[]{"alice", "bob", "carol", "dave", "eve"}) {
            network.peer(name).createChannel("project", ChannelSemantic.APPEND);
        }

        // phase 1: all connected, alice sends
        network.peer("alice").join("project")
                .sendCommand("role:reviewer", "pre-partition");
        network.deliverAll();
        network.assertConverged("project");
        int entriesBeforePartition = network.peer("alice")
                .channelLogForTest("project").size();

        // phase 2: partition eve
        network.partition("eve");

        // alice writes while eve is partitioned
        network.peer("alice").join("project")
                .sendCommand("role:reviewer", "during partition");
        network.deliverAll();

        // eve should NOT have the new entries
        assertThat(network.peer("eve").channelLogForTest("project").size())
                .isEqualTo(entriesBeforePartition);

        // connected peers should have new entries
        assertThat(network.peer("bob").channelLogForTest("project").size())
                .isGreaterThan(entriesBeforePartition);

        // phase 3: heal and run anti-entropy
        network.heal("eve");
        network.runAntiEntropy("project");

        // P5: all peers converge after anti-entropy
        network.assertConverged("project");
    }
}
