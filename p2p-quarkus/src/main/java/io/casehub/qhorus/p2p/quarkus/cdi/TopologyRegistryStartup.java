package io.casehub.qhorus.p2p.quarkus.cdi;

import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.store.CrossTenantChannelStore;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import io.quarkus.runtime.StartupEvent;

import java.util.logging.Logger;

@ApplicationScoped
public class TopologyRegistryStartup {

    private static final Logger LOG = Logger.getLogger(TopologyRegistryStartup.class.getName());

    @Inject
    ChannelTopologyRegistry topologyRegistry;

    @Inject
    CrossTenantChannelStore channelStore;

    @Inject
    QhorusPeer peer;

    void onStartup(@Observes StartupEvent event) {
        registerServerChannels();
        registerP2PChannels();
    }

    private void registerServerChannels() {
        for (var channel : channelStore.listAll()) {
            try {
                topologyRegistry.register(channel.id(), channel.name(), ChannelTopology.SERVER);
            } catch (Exception e) {
                LOG.warning("Failed to register server channel " + channel.name() + ": " + e.getMessage());
            }
        }
    }

    private void registerP2PChannels() {
        for (var channelEvent : peer.channels()) {
            try {
                topologyRegistry.register(channelEvent.channelId(), channelEvent.channelName(), ChannelTopology.P2P);
            } catch (Exception e) {
                LOG.warning("Failed to register P2P channel " + channelEvent.channelName() + ": " + e.getMessage());
            }
        }
    }
}
