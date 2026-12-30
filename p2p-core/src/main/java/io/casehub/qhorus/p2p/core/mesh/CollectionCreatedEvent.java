package io.casehub.qhorus.p2p.core.mesh;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;

import java.util.UUID;

public record CollectionCreatedEvent(
        UUID collectionId,
        String name,
        CollectionSemantic semantic,
        boolean audited,
        String serializerType,
        String creatorDid,
        HybridLogicalClock timestamp
) {}
