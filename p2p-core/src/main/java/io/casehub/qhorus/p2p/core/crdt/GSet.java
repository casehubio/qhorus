package io.casehub.qhorus.p2p.core.crdt;

import java.util.HashSet;
import java.util.Set;

public record GSet<E>(Set<E> elements) implements Crdt<GSet<E>> {

    public GSet {
        elements = Set.copyOf(elements);
    }

    public static <E> GSet<E> empty() {
        return new GSet<>(Set.of());
    }

    public GSet<E> add(E element) {
        var updated = new HashSet<>(elements);
        updated.add(element);
        return new GSet<>(updated);
    }

    public boolean contains(E element) {
        return elements.contains(element);
    }

    public int size() {
        return elements.size();
    }

    @Override
    public GSet<E> merge(GSet<E> other) {
        var merged = new HashSet<>(elements);
        merged.addAll(other.elements);
        return new GSet<>(merged);
    }
}
