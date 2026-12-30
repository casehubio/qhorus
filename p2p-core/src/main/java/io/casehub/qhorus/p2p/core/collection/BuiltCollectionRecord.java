package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.CollectionDescriptor;
import io.casehub.qhorus.p2p.api.collection.ReplicatedCollection;

public record BuiltCollectionRecord(
        ReplicatedCollection<?, ?> collection,
        CollectionDescriptor descriptor,
        GossipReplicationStrategy strategy) {}
