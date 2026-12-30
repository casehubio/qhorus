package io.casehub.qhorus.p2p.api.collection;

import java.util.Optional;

public interface ReplicatedCollection<K, V> {

    void put(K key, V value);

    V get(K key);

    Optional<V> tryGet(K key);

    void delete(K key);

    void subscribe(CollectionListener<K, V> listener);

    CollectionDescriptor descriptor();
}
