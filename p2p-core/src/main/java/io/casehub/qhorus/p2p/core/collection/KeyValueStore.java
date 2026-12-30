package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.LocalStore;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public class KeyValueStore<K, V> implements LocalStore<K, V> {

    private final ConcurrentHashMap<K, V> data = new ConcurrentHashMap<>();
    private final List<BiConsumer<K, V>> listeners = new CopyOnWriteArrayList<>();

    public static <K, V> KeyValueStore<K, V> inMemory() {
        return new KeyValueStore<>();
    }

    @Override
    public void write(K key, V value) {
        data.put(key, value);
        listeners.forEach(l -> l.accept(key, value));
    }

    @Override
    public V read(K key) {
        return data.get(key);
    }

    @Override
    public void remove(K key) {
        data.remove(key);
        listeners.forEach(l -> l.accept(key, null));
    }

    @Override
    public boolean isSelfReplicating() {
        return false;
    }

    @Override
    public void triggerSync() {}

    @Override
    public void registerChangeListener(BiConsumer<K, V> listener) {
        listeners.add(listener);
    }
}
