package io.casehub.qhorus.p2p.quarkus.metrics;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class P2PMetrics {

    private final Counter dispatchCounter;

    @Inject
    public P2PMetrics(QhorusPeer peer, DiscoveryProvider discovery, MeterRegistry registry) {
        this.dispatchCounter = registry.counter("qhorus.p2p.dispatches");

        registry.gauge("qhorus.p2p.peers.active", discovery,
                d -> d.activePeers().size());

        registry.gauge("qhorus.p2p.channels", peer,
                p -> p.channels().size());

        registry.gauge("qhorus.p2p.peer.active", peer,
                p -> p.state() == PeerState.ACTIVE ? 1.0 : 0.0);
    }

    public void recordDispatch() {
        dispatchCounter.increment();
    }
}
