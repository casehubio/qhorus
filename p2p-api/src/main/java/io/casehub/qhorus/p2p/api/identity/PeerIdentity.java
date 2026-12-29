package io.casehub.qhorus.p2p.api.identity;

import java.security.KeyPair;

public record PeerIdentity(String did, KeyPair keyPair) {
}
