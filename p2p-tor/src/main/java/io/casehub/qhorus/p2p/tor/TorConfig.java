package io.casehub.qhorus.p2p.tor;

import java.util.List;

public record TorConfig(
        String runtime,
        int onionPort,
        List<String> bootstrapPeers,
        String socksHost,
        int socksPort,
        int controlPort) {

    public TorConfig {
        bootstrapPeers = List.copyOf(bootstrapPeers);
    }

    public static TorConfig defaults() {
        return new TorConfig("external", 9080, List.of(), "127.0.0.1", 9050, 9051);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String runtime = "external";
        private int onionPort = 9080;
        private List<String> bootstrapPeers = List.of();
        private String socksHost = "127.0.0.1";
        private int socksPort = 9050;
        private int controlPort = 9051;

        private Builder() {}

        public Builder runtime(String runtime) { this.runtime = runtime; return this; }
        public Builder onionPort(int port) { this.onionPort = port; return this; }
        public Builder bootstrapPeers(List<String> peers) { this.bootstrapPeers = peers; return this; }
        public Builder bootstrapPeers(String... peers) { this.bootstrapPeers = List.of(peers); return this; }
        public Builder socksHost(String host) { this.socksHost = host; return this; }
        public Builder socksPort(int port) { this.socksPort = port; return this; }
        public Builder controlPort(int port) { this.controlPort = port; return this; }

        public TorConfig build() {
            return new TorConfig(runtime, onionPort, bootstrapPeers, socksHost, socksPort, controlPort);
        }
    }
}
