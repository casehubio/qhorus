package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Logger;

public class Libp2pDiscovery implements DiscoveryProvider {

    private static final Logger LOG = Logger.getLogger(Libp2pDiscovery.class.getName());

    private final Libp2pTransport transport;
    private final List<PeerInfo> peers = new CopyOnWriteArrayList<>();
    private Consumer<PeerInfo> onJoined;
    private Consumer<PeerInfo> onLeft;

    public Libp2pDiscovery(Libp2pTransport transport) {
        this.transport = transport;
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {
        this.onJoined = onPeerJoined;
        this.onLeft = onPeerLeft;

        List<String> bootstrapPeers = transport.bootstrapPeers();
        if (bootstrapPeers.isEmpty()) {
            return;
        }

        int connected = 0;
        for (String multiaddr : bootstrapPeers) {
            if (transport.connectBootstrap(multiaddr)) {
                connected++;
                String did = extractDidFromMultiaddr(multiaddr);
                PeerInfo peerInfo = new PeerInfo(did, multiaddr, 0, List.of());
                peers.add(peerInfo);
                if (onJoined != null) {
                    onJoined.accept(peerInfo);
                }
            }
        }

        if (connected == 0) {
            throw new IllegalStateException("All bootstrap peers unreachable");
        }

        if (connected < bootstrapPeers.size()) {
            LOG.warning("Only " + connected + "/" + bootstrapPeers.size() + " bootstrap peers reachable");
        }
    }

    @Override
    public List<PeerInfo> activePeers() {
        return Collections.unmodifiableList(new ArrayList<>(peers));
    }

    @Override
    public void stop() {
        peers.clear();
    }

    public void onPeerConnected(PeerInfo peer) {
        if (!peers.contains(peer)) {
            peers.add(peer);
            if (onJoined != null) {
                onJoined.accept(peer);
            }
        }
    }

    public void onPeerDisconnected(PeerInfo peer) {
        if (peers.remove(peer)) {
            if (onLeft != null) {
                onLeft.accept(peer);
            }
        }
    }

    private String extractDidFromMultiaddr(String multiaddr) {
        int p2pIdx = multiaddr.lastIndexOf("/p2p/");
        if (p2pIdx >= 0) {
            return "did:key:" + multiaddr.substring(p2pIdx + 5);
        }
        return "did:key:unknown-" + multiaddr.hashCode();
    }
}
