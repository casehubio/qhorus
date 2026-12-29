package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class JGroupsTransportTest {

    private JGroupsTransport transportA;
    private JGroupsTransport transportB;

    @BeforeEach
    void setUp() {
        transportA = JGroupsTransport.defaults();
        transportB = JGroupsTransport.defaults();
    }

    @AfterEach
    void tearDown() {
        transportA.stop();
        transportB.stop();
    }

    @Test
    void two_nodes_discover_each_other() throws Exception {
        var latch = new CountDownLatch(1);
        List<TransportMessage> received = new CopyOnWriteArrayList<>();

        transportA.start(peerInfo("did:a"), msg -> {});
        transportB.start(peerInfo("did:b"), msg -> {
            received.add(msg);
            latch.countDown();
        });

        Thread.sleep(500);

        var view = transportA.jChannel().getView();
        assertEquals(2, view.size());
    }

    @Test
    void send_message_a_to_b() throws Exception {
        var latch = new CountDownLatch(1);
        List<TransportMessage> received = new CopyOnWriteArrayList<>();

        transportA.start(peerInfo("did:a"), msg -> {});
        transportB.start(peerInfo("did:b"), msg -> {
            received.add(msg);
            latch.countDown();
        });

        Thread.sleep(500);

        transportA.send(peerInfo("did:b"),
                new TransportMessage("GOSSIP", "hello".getBytes(StandardCharsets.UTF_8), "did:a"));

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Message should be received within 5s");
        assertEquals(1, received.size());
        assertEquals("GOSSIP", received.get(0).type());
        assertEquals("did:a", received.get(0).senderDid());
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), received.get(0).payload());
    }

    @Test
    void broadcast_reaches_all_nodes() throws Exception {
        var latch = new CountDownLatch(1);
        List<TransportMessage> receivedB = new CopyOnWriteArrayList<>();

        transportA.start(peerInfo("did:a"), msg -> {});
        transportB.start(peerInfo("did:b"), msg -> {
            receivedB.add(msg);
            latch.countDown();
        });

        Thread.sleep(500);

        transportA.broadcast(
                new TransportMessage("SYNC", "broadcast-data".getBytes(StandardCharsets.UTF_8), "did:a"));

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertFalse(receivedB.isEmpty());
    }

    private static PeerInfo peerInfo(String did) {
        return new PeerInfo(did, "localhost", 0, List.of());
    }
}
