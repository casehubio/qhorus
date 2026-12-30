package io.casehub.qhorus.p2p.api.collection;

public interface CollectionSerializer<K, V> {

    byte[] serializeValue(V value);

    V deserializeValue(byte[] bytes);

    String serializeKey(K key);

    K deserializeKey(String key);
}
