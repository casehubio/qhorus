package io.casehub.qhorus.p2p.api.collection;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;

public interface CollectionListener<K, V> {

    void onChanged(K key, V value, ChangeOrigin origin);

    default void onConverged(K key, V lastKnownValue) {}

    default void onPeerSynced(PeerInfo peer) {}

    default void onConflict(K key) {}

    default void onPushFailed(K key, Exception cause) {}
}
