package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatedNetworkTest {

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
    void deliverAll_flushes_broadcast_to_all_peers() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);

        network.peer("alice").join("ch").sendCommand("role:reviewer", "review this");
        network.deliverAll();

        assertThat(network.peer("bob").channelLogForTest("ch").size()).isGreaterThan(0);
    }

    @Test
    void partition_drops_messages_to_partitioned_peer() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("carol").createChannel("ch", ChannelSemantic.APPEND);

        network.partition("carol");
        network.peer("alice").join("ch").sendCommand("role:reviewer", "msg during partition");
        network.deliverAll();

        assertThat(network.peer("bob").channelLogForTest("ch").size()).isGreaterThan(0);
        assertThat(network.peer("carol").channelLogForTest("ch").size()).isEqualTo(0);
    }

    @Test
    void heal_restores_delivery() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);

// partition bob — no messages sent during partition
        network.partition("bob");

// verify bob can't receive while partitioned
        network.peer("alice").join("ch").sendCommand("role:reviewer", "lost");
        network.deliverAll();
        assertThat(network.peer("bob").channelLogForTest("ch").size()).isEqualTo(0);

// heal and use anti-entropy to sync missed entries, then send new ones
        network.heal("bob");
        network.runAntiEntropy("ch");

// now bob has the old entries; new messages chain correctly
        network.peer("alice").join("ch").sendCommand("role:reviewer", "found");
        network.deliverAll();
        assertThat(network.peer("bob").channelLogForTest("ch").size()).isGreaterThan(2);
    }

    @Test
    void runAntiEntropy_syncs_diverged_peers() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);

        network.partition("bob");
        network.peer("alice").join("ch").sendCommand("role:reviewer", "missed");
        network.deliverAll();
        assertThat(network.peer("bob").channelLogForTest("ch").size()).isEqualTo(0);

        network.heal("bob");
        network.runAntiEntropy("ch");

        assertThat(network.peer("bob").channelLogForTest("ch").size())
                .isEqualTo(network.peer("alice").channelLogForTest("ch").size());
    }

    @Test
    void assertConverged_passes_when_peers_agree() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);

        network.peer("alice").join("ch").sendCommand("role:reviewer", "msg");
        network.deliverAll();

        assertThatCode(() -> network.assertConverged("ch")).doesNotThrowAnyException();
    }

    @Test
    void assertConverged_fails_when_peers_diverge() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.startAll();

        network.peer("alice").createChannel("ch", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("ch", ChannelSemantic.APPEND);

// partition, send, heal — peers diverge
        network.partition("bob");
        network.peer("alice").join("ch").sendCommand("role:reviewer", "diverged");
        network.deliverAll();
        network.heal("bob");

// now both are connected but diverged — assertConverged should fail
        assertThatThrownBy(() -> network.assertConverged("ch"))
                .isInstanceOf(AssertionError.class);
    }
}
