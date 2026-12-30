package io.casehub.qhorus.p2p.i2p;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * DiscoveryProvider for I2P-based peers.
 *
 * <p>Tracks peers by their I2P destination addresses. Bootstrap peers are
 * configured as known I2P destinations. No IP addresses are exposed.
 */
public class I2pDiscovery implements DiscoveryProvider {

    private static final Logger LOG = Logger.getLogger(I2pDiscovery.class.getName());

    private final I2pTransport transport;
    private final List<String> bootstrapDestinations;
    private final Map<String, PeerInfo> peers = new ConcurrentHashMap<>();
    private volatile Consumer<PeerInfo> onPeerJoined;
    private volatile Consumer<PeerInfo> onPeerLeft;

    public I2pDiscovery(I2pTransport transport) {
        this(transport, List.of());
    }

    public I2pDiscovery(I2pTransport transport, List<String> bootstrapDestinations) {
        this.transport = transport;
        this.bootstrapDestinations = List.copyOf(bootstrapDestinations);
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {
        this.onPeerJoined = onPeerJoined;
        this.onPeerLeft = onPeerLeft;

        for (String dest : bootstrapDestinations) {
            PeerInfo bootstrap = new PeerInfo("unknown", dest, 0, List.of());
            peers.put(dest, bootstrap);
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

    public List<String> bootstrapDestinations() {
        return bootstrapDestinations;
    }
}
