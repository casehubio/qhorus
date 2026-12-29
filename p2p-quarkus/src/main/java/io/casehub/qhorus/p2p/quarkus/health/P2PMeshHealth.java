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
public class P2PMeshHealth implements HealthCheck {

    private final QhorusPeer peer;
    private final DiscoveryProvider discovery;

    @Inject
    public P2PMeshHealth(QhorusPeer peer, DiscoveryProvider discovery) {
        this.peer = peer;
        this.discovery = discovery;
    }

    @Override
    public HealthCheckResponse call() {
        PeerState state = peer.state();
        int peerCount = discovery.activePeers().size();

        if (state == PeerState.ACTIVE && peerCount > 0) {
            return HealthCheckResponse.named("p2p-mesh")
                    .up()
                    .withData("peers", peerCount)
                    .build();
        }

        var builder = HealthCheckResponse.named("p2p-mesh").down();
        if (state != PeerState.ACTIVE) {
            builder.withData("state", state.name());
        }
        builder.withData("peers", peerCount);
        return builder.build();
    }
}
