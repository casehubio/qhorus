package io.casehub.qhorus.p2p.quarkus.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Optional;

@ConfigMapping(prefix = "casehub.qhorus.p2p")
public interface P2PConfig {

    @WithDefault("true")
    boolean enabled();

    @WithDefault("jgroups")
    String transport();

    Optional<String> keyFile();

    @WithDefault("qhorus-p2p")
    String clusterName();

    @WithDefault("5")
    int convergenceWindowSeconds();
}
