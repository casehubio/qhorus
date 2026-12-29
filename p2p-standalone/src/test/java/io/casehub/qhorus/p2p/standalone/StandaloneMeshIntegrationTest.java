package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.jgroups.JGroupsDiscovery;
import io.casehub.qhorus.p2p.jgroups.JGroupsTransport;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import io.casehub.qhorus.p2p.standalone.message.P2PMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StandaloneMeshIntegrationTest {

    private QhorusPeer peerA;
    private QhorusPeer peerB;

    @BeforeEach
    void setUp() throws Exception {
        var identityA = new Ed25519Identity();
        var identityB = new Ed25519Identity();

        var transportA = JGroupsTransport.defaults();
        var transportB = JGroupsTransport.defaults();

        peerA = QhorusPeer.builder()
                .identity(identityA.generate())
                .transport(transportA)
                .discovery(new JGroupsDiscovery(transportA))
                .capabilities("requester")
                .build();

        peerB = QhorusPeer.builder()
                .identity(identityB.generate())
                .transport(transportB)
                .discovery(new JGroupsDiscovery(transportB))
                .capabilities("code-review")
                .build();

        peerA.start();
        peerB.start();
        Thread.sleep(2000);
    }

    @AfterEach
    void tearDown() {
        peerA.stop();
        peerB.stop();
    }

    @Test
    void two_peers_exchange_command_and_response() throws Exception {
        P2PChannel channelA = peerA.createChannel("test-project", ChannelSemantic.APPEND);
        Thread.sleep(500);

        P2PChannel channelB = peerB.createChannel("test-project", ChannelSemantic.APPEND);

        var responseLatch = new CountDownLatch(1);
        channelB.subscribeMessages(msg -> {
            if ("COMMAND".equals(msg.eventType()) && peerB.isAddressedToMe(msg.payload())) {
                channelB.respond(msg.payload().correlationId(), "reviewed — looks good");
                responseLatch.countDown();
            }
        });

        channelA.sendCommand("role:code-review", "review PR #42");

        assertTrue(responseLatch.await(10, TimeUnit.SECONDS),
                "Peer B should receive the command and respond");

        Thread.sleep(1000);
        var entriesA = channelA.entries();
        boolean hasResponse = entriesA.stream()
                .anyMatch(e -> e.domain() == EventDomain.MESSAGE && "RESPONSE".equals(e.eventType()));
        assertTrue(hasResponse, "Peer A should see the response via gossip");
    }

    @Test
    void commitment_lifecycle_across_two_peers() throws Exception {
        P2PChannel channelA = peerA.createChannel("commit-test", ChannelSemantic.APPEND);
        Thread.sleep(500);
        P2PChannel channelB = peerB.createChannel("commit-test", ChannelSemantic.APPEND);

        String commitId = channelA.createCommitment(peerB.identity().did());
        assertEquals(CommitmentState.OPEN, channelA.commitmentState(commitId));

        Thread.sleep(1000);

        channelB.acknowledgeCommitment(commitId);
        channelB.fulfillCommitment(commitId);

        Thread.sleep(1000);

        assertEquals(CommitmentState.FULFILLED, channelB.commitmentState(commitId));
    }
}
