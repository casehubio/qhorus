package io.casehub.qhorus.p2p.api.transport;

import java.util.List;
import java.util.function.Consumer;

public interface DiscoveryProvider {

    void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft);

    List<PeerInfo> activePeers();

    void stop();
}
