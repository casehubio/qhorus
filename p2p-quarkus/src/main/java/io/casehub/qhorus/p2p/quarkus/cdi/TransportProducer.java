package io.casehub.qhorus.p2p.quarkus.cdi;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.quarkus.config.P2PConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.util.logging.Logger;

@ApplicationScoped
public class TransportProducer {

    private static final Logger LOG = Logger.getLogger(TransportProducer.class.getName());

    @Inject
    P2PConfig config;

    private volatile TransportProvider cachedTransport;
    private volatile DiscoveryProvider cachedDiscovery;

    @Produces
    @Singleton
    public TransportProvider transportProvider() {
        if (cachedTransport != null) return cachedTransport;
        cachedTransport = createTransport();
        return cachedTransport;
    }

    @Produces
    @Singleton
    public DiscoveryProvider discoveryProvider() {
        if (cachedDiscovery != null) return cachedDiscovery;
        cachedDiscovery = createDiscovery();
        return cachedDiscovery;
    }

    private TransportProvider createTransport() {
        return switch (config.transport()) {
            case "jgroups" -> {
                LOG.info("Creating JGroups transport");
                yield io.casehub.qhorus.p2p.jgroups.JGroupsTransport.defaults();
            }
            case "libp2p" -> {
                LOG.info("Creating libp2p transport");
                yield io.casehub.qhorus.p2p.libp2p.Libp2pTransport.builder().build();
            }
            default -> throw new IllegalStateException(
                    "Unknown transport: " + config.transport() + " — expected 'jgroups' or 'libp2p'");
        };
    }

    private DiscoveryProvider createDiscovery() {
        return switch (config.transport()) {
            case "jgroups" -> {
                var transport = (io.casehub.qhorus.p2p.jgroups.JGroupsTransport) transportProvider();
                yield new io.casehub.qhorus.p2p.jgroups.JGroupsDiscovery(transport);
            }
            case "libp2p" -> {
                var transport = (io.casehub.qhorus.p2p.libp2p.Libp2pTransport) transportProvider();
                yield new io.casehub.qhorus.p2p.libp2p.Libp2pDiscovery(transport);
            }
            default -> throw new IllegalStateException(
                    "Unknown transport: " + config.transport() + " — expected 'jgroups' or 'libp2p'");
        };
    }
}
