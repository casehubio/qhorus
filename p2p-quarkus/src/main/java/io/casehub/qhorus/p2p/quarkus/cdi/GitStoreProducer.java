package io.casehub.qhorus.p2p.quarkus.cdi;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.mesh.CollectionRegistry;
import io.casehub.qhorus.p2p.git.GitStore;
import io.casehub.qhorus.p2p.quarkus.config.GitStoreConfig;
import io.casehub.qhorus.p2p.quarkus.config.P2PConfig;
import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

@ApplicationScoped
@IfBuildProperty(name = "casehub.qhorus.p2p.git.enabled", stringValue = "true", enableIfMissing = false)
public class GitStoreProducer {

    private static final Logger LOG = Logger.getLogger(GitStoreProducer.class.getName());

    @Inject
    GitStoreConfig gitConfig;

    @Inject
    P2PConfig p2pConfig;

    @Inject
    PeerIdentity identity;

    @Inject
    Instance<CollectionRegistry> registryInstance;

    private final List<GitStore> stores = new ArrayList<>();

    @PostConstruct
    void init() {
        gitConfig.collections().forEach((name, config) -> {
            var semantic = CollectionSemantic.valueOf(config.semantic());
            var store = config.remoteUrl().isPresent()
                        ? GitStore.repo(Path.of(config.path()), config.remoteUrl().get(),
                                        identity, semantic, p2pConfig.convergenceWindowSeconds())
                        : GitStore.localOnly(Path.of(config.path()), identity, semantic,
                                             p2pConfig.convergenceWindowSeconds());
            store.startFetching(gitConfig.fetchIntervalSeconds());
            stores.add(store);

            if (registryInstance.isResolvable()) {
                registryInstance.get().createCollection(name, semantic,
                                                        config.audited(), "git", identity);
            }

            LOG.info("GitStore created for collection: " + name);
        });
    }

    @PreDestroy
    void shutdown() {
        for (var store : stores) {
            try {store.close();} catch (Exception e) {LOG.warning("Error closing GitStore: " + e.getMessage());}
        }
    }

    public List<GitStore> stores() {
        return List.copyOf(stores);
    }
}
