package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChannelLifecycleSimulatorTest {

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
    void S1_8_channel_entries_propagate_to_all_joined_peers() {
        network.addPeer("alice", "requester");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.startAll();

        // all peers join the same channel independently
        network.peer("alice").createChannel("project", ChannelSemantic.APPEND);
        network.peer("bob").createChannel("project", ChannelSemantic.APPEND);
        network.peer("carol").createChannel("project", ChannelSemantic.APPEND);

        // alice sends a command
        network.peer("alice").join("project")
                .sendCommand("role:reviewer", "review this");
        network.deliverAll();

        // verify bob received it
        var bobLog = network.peer("bob").channelLogForTest("project");
        assertThat(bobLog.causalOrder().stream()
                .anyMatch(e -> e.domain() == EventDomain.MESSAGE
                        && "COMMAND".equals(e.eventType())))
                .isTrue();

        // bob responds — find the correlation ID from the command entry
        var commandEntry = bobLog.causalOrder().stream()
                .filter(e -> "COMMAND".equals(e.eventType()))
                .findFirst().orElseThrow();
        String payload = commandEntry.payload();
        // MessagePayload JSON has correlationId field
        String correlationId = payload.split("\"correlationId\":\"")[1].split("\"")[0];

        network.peer("bob").join("project")
                .respond(correlationId, "looks good");
        network.deliverAll();

        // P6: all peers have the same entries — channel lifecycle works
        network.assertConverged("project");

        // verify carol (observer) received both command and response
        var carolLog = network.peer("carol").channelLogForTest("project");
        boolean hasCommand = carolLog.causalOrder().stream()
                .anyMatch(e -> "COMMAND".equals(e.eventType()));
        boolean hasResponse = carolLog.causalOrder().stream()
                .anyMatch(e -> "RESPONSE".equals(e.eventType()));
        assertThat(hasCommand).as("carol has COMMAND").isTrue();
        assertThat(hasResponse).as("carol has RESPONSE").isTrue();
    }
}
