package io.casehub.qhorus.p2p.core.collection;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.p2p.api.collection.CollectionSerializer;

public class JsonCollectionSerializer<K, V> implements CollectionSerializer<K, V> {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final Class<V> valueType;

    public JsonCollectionSerializer(Class<V> valueType) {
        this.valueType = valueType;
    }

    public static <K, V> JsonCollectionSerializer<K, V> forType(Class<V> valueType) {
        return new JsonCollectionSerializer<>(valueType);
    }

    @Override
    public byte[] serializeValue(V value) {
        try {
            return MAPPER.writeValueAsBytes(value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public V deserializeValue(byte[] bytes) {
        try {
            return MAPPER.readValue(bytes, valueType);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public String serializeKey(K key) {
        return key.toString();
    }

    @SuppressWarnings("unchecked")
    @Override
    public K deserializeKey(String key) {
        return (K) key;
    }
}
