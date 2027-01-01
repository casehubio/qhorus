package io.casehub.qhorus.p2p.quarkus.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Map;
import java.util.Optional;

@ConfigMapping(prefix = "casehub.qhorus.p2p.git")
public interface GitStoreConfig {

    @WithDefault("30")
    int fetchIntervalSeconds();

    Map<String, GitCollectionConfig> collections();

    interface GitCollectionConfig {
        String path();
        Optional<String> remoteUrl();
        @WithDefault("LAST_WRITE")
        String semantic();
        @WithDefault("true")
        boolean audited();
    }
}
