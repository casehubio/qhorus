package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class MessageDispatcherTest {

    @Test
    void gossip_envelope_routed_to_handler() {
        var dispatcher = new MessageDispatcher();
        var received = new AtomicReference<TransportMessage>();
        dispatcher.register("GOSSIP_ENVELOPE", received::set);
        var msg = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1}, "did:key:abc");
        dispatcher.handleIncoming(msg);
        assertThat(received.get()).isSameAs(msg);
    }

    @Test
    void collection_change_routed_to_handler() {
        var dispatcher = new MessageDispatcher();
        var received = new AtomicReference<TransportMessage>();
        dispatcher.register("COLLECTION_CHANGE", received::set);
        var msg = new TransportMessage("COLLECTION_CHANGE", new byte[]{2}, "did:key:abc");
        dispatcher.handleIncoming(msg);
        assertThat(received.get()).isSameAs(msg);
    }

    @Test
    void unknown_type_does_not_throw() {
        var dispatcher = new MessageDispatcher();
        var msg = new TransportMessage("UNKNOWN", new byte[]{3}, "did:key:abc");
        dispatcher.handleIncoming(msg);
    }

    @Test
    void multiple_types_route_independently() {
        var dispatcher = new MessageDispatcher();
        var gossip = new AtomicReference<TransportMessage>();
        var collection = new AtomicReference<TransportMessage>();
        dispatcher.register("GOSSIP_ENVELOPE", gossip::set);
        dispatcher.register("COLLECTION_CHANGE", collection::set);

        var msg1 = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1}, "did:key:a");
        var msg2 = new TransportMessage("COLLECTION_CHANGE", new byte[]{2}, "did:key:b");
        dispatcher.handleIncoming(msg1);
        dispatcher.handleIncoming(msg2);

        assertThat(gossip.get()).isSameAs(msg1);
        assertThat(collection.get()).isSameAs(msg2);
    }
}
