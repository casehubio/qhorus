package io.casehub.qhorus.p2p.core.sync;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

public interface Hashable {
    MerkleHash hash();
}
