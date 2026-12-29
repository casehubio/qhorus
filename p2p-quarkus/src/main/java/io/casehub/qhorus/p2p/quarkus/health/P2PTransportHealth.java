package io.casehub.qhorus.p2p.quarkus.health;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

@Readiness
@ApplicationScoped
public class P2PTransportHealth implements HealthCheck {

    private final QhorusPeer peer;
    private final DiscoveryProvider discovery;

    @Inject
    public P2PTransportHealth(QhorusPeer peer, DiscoveryProvider discovery) {
        this.peer = peer;
        this.discovery = discovery;
    }

    @Override
    public HealthCheckResponse call() {
        PeerState state = peer.state();
        int peerCount = discovery.activePeers().size();

        if (state == PeerState.ACTIVE) {
            return HealthCheckResponse.named("p2p-transport")
                    .up()
                    .withData("peers", peerCount)
                    .build();
        }

        return HealthCheckResponse.named("p2p-transport")
                .down()
                .withData("state", state.name())
                .withData("peers", peerCount)
                .build();
    }
}
