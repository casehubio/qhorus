package io.casehub.qhorus.p2p.quarkus.cdi;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.quarkus.config.P2PConfig;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.nio.file.Path;
import java.util.logging.Logger;

@ApplicationScoped
public class QhorusPeerProducer {

    private static final Logger LOG = Logger.getLogger(QhorusPeerProducer.class.getName());

    @Inject
    P2PConfig config;

    @Produces
    @Singleton
    public PeerIdentity peerIdentity() {
        if (config.keyFile().isPresent()) {
            try {
                return Ed25519Identity.fromKeyFile(Path.of(config.keyFile().get()));
            } catch (Exception e) {
                LOG.warning("Failed to load key file, generating new identity: " + e.getMessage());
            }
        }
        return new Ed25519Identity().generate();
    }

    @Produces
    @ApplicationScoped
    public QhorusPeer qhorusPeer(PeerIdentity identity, TransportProvider transport,
                                  DiscoveryProvider discovery) {
        QhorusPeer peer = QhorusPeer.builder()
                .identity(identity)
                .transport(transport)
                .discovery(discovery)
                .build();
        peer.start();
        return peer;
    }

    public void disposePeer(@Disposes QhorusPeer peer) {
        peer.stop();
    }
}
