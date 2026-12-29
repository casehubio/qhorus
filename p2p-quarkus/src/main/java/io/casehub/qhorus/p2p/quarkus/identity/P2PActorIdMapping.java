package io.casehub.qhorus.p2p.quarkus.identity;

import java.util.Optional;

public interface P2PActorIdMapping {
    Optional<String> mapDid(String did);
}
