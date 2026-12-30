package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class Libp2pTwoPeerIntegrationTest {

    private Libp2pTransport transportA;
    private Libp2pTransport transportB;

    @AfterEach
    void tearDown() {
        if (transportA != null) transportA.stop();
        if (transportB != null) transportB.stop();
    }

    @Test
    void two_peers_exchange_message_via_gossipsub() throws Exception {
        var receivedByB = new CopyOnWriteArrayList<TransportMessage>();
        var latch = new CountDownLatch(1);

        transportA = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        transportA.start(new PeerInfo("did:key:test-a", "", 0, List.of()), msg -> {});

        String peerAAddr = transportA.host().listenAddresses().get(0).toString();

        transportB = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .bootstrapPeers(peerAAddr)
                .build();
        transportB.start(new PeerInfo("did:key:test-b", "", 0, List.of()), msg -> {
            receivedByB.add(msg);
            latch.countDown();
        });

        transportB.connectBootstrap(peerAAddr);
        Thread.sleep(2000);

        transportA.subscribeTopic("test-channel");
        transportB.subscribeTopic("test-channel");
        Thread.sleep(1000);

        var message = new TransportMessage("GOSSIP_ENVELOPE", "hello-world".getBytes(), "did:key:test-a");
        transportA.broadcast(message);

        boolean received = latch.await(10, TimeUnit.SECONDS);

        assertThat(received).as("Peer B should receive the gossip message").isTrue();
        assertThat(receivedByB).isNotEmpty();
        assertThat(receivedByB.get(0).type()).isEqualTo("GOSSIP_ENVELOPE");
    }

    @Test
    void serialization_roundtrip_preserves_payload() throws Exception {
        var original = new TransportMessage("TEST", "payload-data".getBytes(), "did:key:sender");
        byte[] serialized = Libp2pTransport.serialize(original);
        TransportMessage deserialized = Libp2pTransport.deserialize(serialized);

        assertThat(deserialized.type()).isEqualTo(original.type());
        assertThat(deserialized.payload()).isEqualTo(original.payload());
        assertThat(deserialized.senderDid()).isEqualTo(original.senderDid());
    }
}
