package io.casehub.qhorus.p2p.api.collection;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;

import java.util.function.Consumer;

public interface ReplicationStrategy {

    void propagate(CollectionEvent event);

    void onReceived(Consumer<CollectionEvent> handler);

    void syncPeer(PeerInfo peer);
}
