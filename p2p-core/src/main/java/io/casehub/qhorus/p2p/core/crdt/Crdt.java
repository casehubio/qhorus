package io.casehub.qhorus.p2p.core.crdt;

public interface Crdt<T extends Crdt<T>> {

    T merge(T other);
}
