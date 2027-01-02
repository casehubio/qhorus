package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class SimulatedDiscovery implements DiscoveryProvider {

    private final List<PeerInfo> peers = new ArrayList<>();
    private Consumer<PeerInfo> onPeerJoined;
    private Consumer<PeerInfo> onPeerLeft;

    @Override
    public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined,
                      Consumer<PeerInfo> onPeerLeft) {
        this.onPeerJoined = onPeerJoined;
        this.onPeerLeft = onPeerLeft;
    }

    @Override
    public List<PeerInfo> activePeers() {
        return List.copyOf(peers);
    }

    @Override
    public void stop() {
        this.onPeerJoined = null;
        this.onPeerLeft = null;
    }

    public void addPeer(PeerInfo peer) {
        peers.add(peer);
        if (onPeerJoined != null) {
            onPeerJoined.accept(peer);
        }
    }

    public void removePeer(PeerInfo peer) {
        peers.remove(peer);
        if (onPeerLeft != null) {
            onPeerLeft.accept(peer);
        }
    }
}
