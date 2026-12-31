package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class Libp2pTransportTest {

    private Libp2pTransport transport;

    @AfterEach
    void tearDown() {
        if (transport != null) {
            transport.stop();
        }
    }

    @Test
    void start_creates_host_and_begins_listening() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        var received = new CopyOnWriteArrayList<TransportMessage>();
        var peer = new PeerInfo("did:key:test-a", "/ip4/127.0.0.1/tcp/0", 0, List.of());

        transport.start(peer, received::add);

        assertThat(transport.host()).isNotNull();
    }

    @Test
    void stop_closes_host() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        transport.start(new PeerInfo("did:key:test-a", "", 0, List.of()), msg -> {});

        transport.stop();

        assertThat(transport.host()).isNull();
    }

    @Test
    void start_twice_is_idempotent() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        var peer = new PeerInfo("did:key:test-a", "", 0, List.of());

        transport.start(peer, msg -> {});
        assertDoesNotThrow(() -> transport.start(peer, msg -> {}));
    }

    @Test
    void send_after_stop_does_not_throw() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        transport.start(new PeerInfo("did:key:test-a", "", 0, List.of()), msg -> {});
        transport.stop();

        var target = new PeerInfo("did:key:test-b", "", 0, List.of());
        var msg = new TransportMessage("TEST", new byte[]{1, 2}, "did:key:test-a");
        assertDoesNotThrow(() -> transport.send(target, msg));
    }

    @Test
    void send_to_unknown_did_is_noop() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        transport.start(new PeerInfo("did:key:test-a", "", 0, List.of()), msg -> {});

        var target = new PeerInfo("did:key:unknown", "", 0, List.of());
        var msg = new TransportMessage("TEST", new byte[]{1, 2}, "did:key:test-a");
        assertDoesNotThrow(() -> transport.send(target, msg));
    }

    @Test
    void broadcast_after_stop_does_not_throw() {
        transport = Libp2pTransport.builder()
                .listenAddress("/ip4/127.0.0.1/tcp/0")
                .build();
        transport.start(new PeerInfo("did:key:test-a", "", 0, List.of()), msg -> {});
        transport.stop();

        var msg = new TransportMessage("TEST", new byte[]{1, 2}, "did:key:test-a");
        assertDoesNotThrow(() -> transport.broadcast(msg));
    }

    @Test
    void builder_defaults() {
        transport = Libp2pTransport.builder().build();
        assertThat(transport.bootstrapPeers()).isEmpty();
    }

    @Test
    void serialization_roundtrip() throws Exception {
        var original = new TransportMessage("GOSSIP_ENVELOPE", "hello".getBytes(), "did:key:test-a");
        byte[] serialized = Libp2pTransport.serialize(original);
        TransportMessage deserialized = Libp2pTransport.deserialize(serialized);

        assertThat(deserialized.type()).isEqualTo("GOSSIP_ENVELOPE");
        assertThat(new String(deserialized.payload())).isEqualTo("hello");
        assertThat(deserialized.senderDid()).isEqualTo("did:key:test-a");
    }

    private Libp2pTransport transportB;

    @Test
    void send_delivers_via_direct_stream() throws Exception {
        transport  = Libp2pTransport.builder()
                                    .listenAddress("/ip4/127.0.0.1/tcp/0")
                                    .build();
        transportB = Libp2pTransport.builder()
                                    .listenAddress("/ip4/127.0.0.1/tcp/0")
                                    .build();

        var receivedByB = new CopyOnWriteArrayList<TransportMessage>();
        var peerA       = new PeerInfo("did:key:test-a", "127.0.0.1", 0, List.of());
        var peerB       = new PeerInfo("did:key:test-b", "127.0.0.1", 0, List.of());

        transport.start(peerA, msg -> {});
        transportB.start(peerB, receivedByB::add);

        String bAddr = transportB.host().listenAddresses().get(0).toString()
                       + "/p2p/" + transportB.host().getPeerId();
        transport.connectBootstrap(bAddr);

        transport.didToPeerIdMap().put("did:key:test-b", transportB.host().getPeerId());

        Thread.sleep(500);

        var msg = new TransportMessage("TEST_DIRECT", "hello-direct".getBytes(), "did:key:test-a");
        transport.send(peerB, msg);

        Thread.sleep(2000);

        assertThat(receivedByB).isNotEmpty();
        assertThat(receivedByB.get(0).type()).isEqualTo("TEST_DIRECT");
        assertThat(new String(receivedByB.get(0).payload())).isEqualTo("hello-direct");

        transportB.stop();
    }

}
