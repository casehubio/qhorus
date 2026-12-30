package io.casehub.qhorus.p2p.api.collection;

public record CollectionDescriptor(
        String name,
        CollectionSemantic semantic,
        boolean audited
) {}
