package io.casehub.qhorus.p2p.api.collection;

import java.util.function.BiConsumer;

public interface LocalStore<K, V> {

    void write(K key, V value);

    V read(K key);

    void remove(K key);

    boolean isSelfReplicating();

    void triggerSync();

    void registerChangeListener(BiConsumer<K, V> listener);
}
