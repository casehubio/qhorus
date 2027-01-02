package io.casehub.qhorus.p2p.tor;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

public class TorDiscovery implements DiscoveryProvider {

    private static final Logger LOG = Logger.getLogger(TorDiscovery.class.getName());

    private final TorRuntime runtime;
    private final List<String> bootstrapOnionAddresses;
    private final Map<String, PeerInfo> peers = new ConcurrentHashMap<>();
    private volatile Consumer<PeerInfo> onPeerJoined;
    private volatile Consumer<PeerInfo> onPeerLeft;

    public TorDiscovery(TorRuntime runtime, List<String> bootstrapOnionAddresses) {
        this.runtime = runtime;
        this.bootstrapOnionAddresses = List.copyOf(bootstrapOnionAddresses);
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {
        this.onPeerJoined = onPeerJoined;
        this.onPeerLeft = onPeerLeft;

        for (String entry : bootstrapOnionAddresses) {
            String[] parts = entry.split(":");
            String address = parts[0];
            int port = parts.length > 1 ? Integer.parseInt(parts[1]) : 9080;
            PeerInfo bootstrap = new PeerInfo("unknown", address, port, List.of());
            peers.put(address, bootstrap);
        }
    }

    @Override
    public List<PeerInfo> activePeers() {
        return List.copyOf(peers.values());
    }

    @Override
    public void stop() {
        peers.clear();
    }

    public void addPeer(PeerInfo peer) {
        PeerInfo prev = peers.put(peer.address(), peer);
        if (prev == null && onPeerJoined != null) {
            onPeerJoined.accept(peer);
        }
    }

    public void removePeer(String address) {
        PeerInfo removed = peers.remove(address);
        if (removed != null && onPeerLeft != null) {
            onPeerLeft.accept(removed);
        }
    }

    public List<String> bootstrapOnionAddresses() {
        return bootstrapOnionAddresses;
    }
}
