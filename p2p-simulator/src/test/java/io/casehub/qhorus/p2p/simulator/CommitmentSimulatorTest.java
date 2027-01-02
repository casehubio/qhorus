package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.CommitmentState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CommitmentSimulatorTest {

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
    void S1_4_commitment_lifecycle_across_three_peers() {
        network.addPeer("obligor", "executor");
        network.addPeer("obligee", "requester");
        network.addPeer("observer", "auditor");
        network.startAll();

        network.peer("obligor").createChannel("contract", ChannelSemantic.APPEND);
        network.peer("obligee").createChannel("contract", ChannelSemantic.APPEND);
        network.peer("observer").createChannel("contract", ChannelSemantic.APPEND);

        // obligee creates a commitment for obligor
        var channel = network.peer("obligee").join("contract");
        String commitId = channel.createCommitment(
                network.peer("obligor").identity().did());
        assertThat(channel.commitmentState(commitId))
                .isEqualTo(CommitmentState.OPEN);
        network.deliverAll();

        // obligor acknowledges
        network.peer("obligor").join("contract")
                .acknowledgeCommitment(commitId);
        network.deliverAll();

        // obligor fulfills
        network.peer("obligor").join("contract")
                .fulfillCommitment(commitId);
        network.deliverAll();

        // P7: all peers converge
        network.assertConverged("contract");

        // verify commitment state is FULFILLED on obligee
        assertThat(network.peer("obligee").join("contract")
                .commitmentState(commitId))
                .isEqualTo(CommitmentState.FULFILLED);
    }
}
