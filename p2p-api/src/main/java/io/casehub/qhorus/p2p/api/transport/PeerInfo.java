package io.casehub.qhorus.p2p.api.transport;

import java.util.List;

public record PeerInfo(String did, String address, int port, List<String> capabilities) {

    public PeerInfo {
        capabilities = List.copyOf(capabilities);
    }
}
