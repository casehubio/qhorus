package io.casehub.qhorus.p2p.core.crdt;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record OrSet<E>(Map<E, Set<String>> elements) implements Crdt<OrSet<E>> {

    public OrSet {
        var copy = new HashMap<E, Set<String>>();
        elements.forEach((k, v) -> copy.put(k, Set.copyOf(v)));
        elements = Map.copyOf(copy);
    }

    public static <E> OrSet<E> empty() {
        return new OrSet<>(Map.of());
    }

    public OrSet<E> add(E element) {
        var updated = new HashMap<>(elements);
        var tags = new HashSet<>(updated.getOrDefault(element, Set.of()));
        tags.add(UUID.randomUUID().toString());
        updated.put(element, tags);
        return new OrSet<>(updated);
    }

    public OrSet<E> remove(E element) {
        var updated = new HashMap<>(elements);
        updated.remove(element);
        return new OrSet<>(updated);
    }

    public boolean contains(E element) {
        var tags = elements.get(element);
        return tags != null && !tags.isEmpty();
    }

    public Set<E> lookup() {
        var result = new HashSet<E>();
        for (var entry : elements.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                result.add(entry.getKey());
            }
        }
        return Set.copyOf(result);
    }

    @Override
    public OrSet<E> merge(OrSet<E> other) {
        var merged = new HashMap<E, Set<String>>();
        var allKeys = new HashSet<>(elements.keySet());
        allKeys.addAll(other.elements.keySet());
        for (E key : allKeys) {
            var tags = new HashSet<>(elements.getOrDefault(key, Set.of()));
            tags.addAll(other.elements.getOrDefault(key, Set.of()));
            if (!tags.isEmpty()) {
                merged.put(key, tags);
            }
        }
        return new OrSet<>(merged);
    }
}
