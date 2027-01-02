package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatedTransportTest {

    @Test
    void broadcast_enqueues_message_for_delivery() {
        var transport = new SimulatedTransport("did:key:alice");
        var received = new ArrayList<TransportMessage>();
        transport.start(new PeerInfo("did:key:alice", "", 0, List.of()), received::add);

        transport.broadcast(new TransportMessage("TEST", new byte[]{1}, "did:key:alice"));

        assertThat(transport.outbox()).hasSize(1);
        assertThat(transport.outbox().get(0).type()).isEqualTo("TEST");
    }

    @Test
    void send_enqueues_message_with_target() {
        var transport = new SimulatedTransport("did:key:alice");
        transport.start(new PeerInfo("did:key:alice", "", 0, List.of()), msg -> {});

        var target = new PeerInfo("did:key:bob", "", 0, List.of());
        transport.send(target, new TransportMessage("DIRECT", new byte[]{2}, "did:key:alice"));

        assertThat(transport.outbox()).hasSize(1);
    }

    @Test
    void deliver_invokes_message_handler() {
        var transport = new SimulatedTransport("did:key:alice");
        var received = new ArrayList<TransportMessage>();
        transport.start(new PeerInfo("did:key:alice", "", 0, List.of()), received::add);

        var msg = new TransportMessage("GOSSIP", new byte[]{3}, "did:key:bob");
        transport.deliver(msg);

        assertThat(received).hasSize(1);
        assertThat(received.get(0).senderDid()).isEqualTo("did:key:bob");
    }

    @Test
    void stop_prevents_delivery() {
        var transport = new SimulatedTransport("did:key:alice");
        var received = new ArrayList<TransportMessage>();
        transport.start(new PeerInfo("did:key:alice", "", 0, List.of()), received::add);
        transport.stop();

        transport.deliver(new TransportMessage("LATE", new byte[0], "did:key:bob"));
        assertThat(received).isEmpty();
    }
}
