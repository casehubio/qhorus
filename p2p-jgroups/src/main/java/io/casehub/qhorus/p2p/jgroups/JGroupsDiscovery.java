package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class JGroupsDiscovery implements DiscoveryProvider {

    private final JGroupsTransport   transport;
    private final List<PeerInfo>     peers = new CopyOnWriteArrayList<>();
    private       Consumer<PeerInfo> onJoined;
    private       Consumer<PeerInfo> onLeft;

    public JGroupsDiscovery(JGroupsTransport transport) {
        this.transport = transport;
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {
        this.onJoined = onPeerJoined;
        this.onLeft   = onPeerLeft;
    }

    public void onViewChange() {
        var addressMap  = transport.addressMap();
        var currentDids = new java.util.HashSet<>(addressMap.values());

        for (PeerInfo existing : peers) {
            if (!currentDids.contains(existing.did())) {
                peers.remove(existing);
                if (onLeft != null) {onLeft.accept(existing);}
            }
        }

        var knownDids = new java.util.HashSet<String>();
        for (PeerInfo p : peers) {knownDids.add(p.did());}

        for (String did : currentDids) {
            if (!knownDids.contains(did)) {
                PeerInfo newPeer = new PeerInfo(did, "", 0, List.of());
                peers.add(newPeer);
                if (onJoined != null) {onJoined.accept(newPeer);}
            }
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
}
